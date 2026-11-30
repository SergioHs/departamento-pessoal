package com.experiment.departamentopessoal.payroll;

import com.experiment.departamentopessoal.auth.domain.UserAccount;
import com.experiment.departamentopessoal.auth.domain.UserAccountRepository;
import com.experiment.departamentopessoal.auth.domain.UserRole;
import com.experiment.departamentopessoal.company.domain.Company;
import com.experiment.departamentopessoal.company.domain.CompanyRepository;
import com.experiment.departamentopessoal.payroll.domain.PayrollEntryRepository;
import com.experiment.departamentopessoal.payroll.domain.PayrollSheetRepository;
import com.experiment.departamentopessoal.worker.domain.Worker;
import com.experiment.departamentopessoal.worker.domain.WorkerRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class PayrollApiIntegrationTest {
    private static final String BASE = "/api/v1/payrolls";
    private static final String PERIOD = "{\"year\":2026,\"month\":11}";
    private static final String PERIOD_QUERY = "?year=2026&month=11";
    private static final String PASSWORD = "test-password";
    private static final String ADMIN_EMAIL = "payroll-admin@example.test";
    private static final String DP_EMAIL = "payroll-dp@example.test";
    private static final String OTHER_EMAIL = "payroll-other@example.test";
    private static final String MANAGER_EMAIL = "payroll-manager@example.test";

    @Value("${local.server.port}")
    private int port;
    @Autowired private CompanyRepository companies;
    @Autowired private WorkerRepository workers;
    @Autowired private UserAccountRepository users;
    @Autowired private PayrollSheetRepository sheets;
    @Autowired private PayrollEntryRepository entries;
    @Autowired private PasswordEncoder passwordEncoder;

    private final HttpClient client = HttpClient.newHttpClient();
    private UUID workerId;
    private UUID otherWorkerId;
    private String adminToken;
    private String dpToken;
    private String otherToken;
    private String managerToken;

    @BeforeEach
    void setUp() throws Exception {
        cleanUp();
        Company company = companies.save(new Company("Empresa A", null, true));
        Company other = companies.save(new Company("Empresa B", null, true));
        workerId = workers.save(worker(company, "Colaborador A", "11111111111")).getId();
        otherWorkerId = workers.save(worker(other, "Colaborador B", "22222222222")).getId();
        createUser(company, ADMIN_EMAIL, UserRole.ADMIN);
        createUser(company, DP_EMAIL, UserRole.DP);
        createUser(other, OTHER_EMAIL, UserRole.ADMIN);
        createUser(company, MANAGER_EMAIL, UserRole.GESTOR);
        adminToken = login(ADMIN_EMAIL);
        dpToken = login(DP_EMAIL);
        otherToken = login(OTHER_EMAIL);
        managerToken = login(MANAGER_EMAIL);
    }

    @AfterEach
    void cleanUp() {
        entries.deleteAll();
        sheets.deleteAll();
        users.deleteAll();
        workers.deleteAll();
        companies.deleteAll();
    }

    @Test
    void manualLifecycleRecalculatesAndPreservesClosedSnapshot() throws Exception {
        HttpResponse<String> created = send("POST", BASE, PERIOD, adminToken);
        assertStatus(created, HttpStatus.OK);
        assertThat(created.body()).contains("\"status\":\"ABERTA\"", "\"calculationVersion\":0",
                "\"entries\":[]", "\"simulationOnly\":true", "\"snapshot\":null");
        UUID payrollId = id(created.body());
        String path = BASE + "/" + payrollId;

        HttpResponse<String> earning = send("POST", path + "/entries",
                entry(workerId, "PROVENTO", "Ajuste", "100.10"), dpToken);
        assertStatus(earning, HttpStatus.OK);
        UUID earningId = entryId(earning.body());
        HttpResponse<String> deduction = send("POST", path + "/entries",
                entry(workerId, "DESCONTO", "Desconto", "120.25"), dpToken);
        assertStatus(deduction, HttpStatus.OK);
        assertThat(deduction.body()).contains("\"earningsTotal\":100.10", "\"deductionsTotal\":120.25",
                "\"netTotal\":-20.15", "\"calculationVersion\":2");

        HttpResponse<String> updated = send("PUT", path + "/entries/" + earningId,
                entry(workerId, "PROVENTO", "Ajuste atualizado", "150.00"), adminToken);
        assertStatus(updated, HttpStatus.OK);
        assertThat(updated.body()).contains("\"earningsTotal\":150.00", "\"netTotal\":29.75",
                "\"calculationVersion\":3");

        assertStatus(send("POST", path + "/check", null, adminToken), HttpStatus.CONFLICT);
        assertStatus(send("POST", path + "/preview", null, dpToken), HttpStatus.OK);
        assertStatus(send("DELETE", path + "/entries/" + earningId, null, dpToken), HttpStatus.CONFLICT);
        assertStatus(send("POST", path + "/check", null, dpToken), HttpStatus.OK);
        HttpResponse<String> closed = send("POST", path + "/close", null, dpToken);
        assertStatus(closed, HttpStatus.OK);
        assertThat(closed.body()).contains("\"status\":\"FECHADA\"", "\"snapshot\":{",
                "\"companyId\":", "\"calculationVersion\":3", "\"Ajuste atualizado\"",
                "\"earningsTotal\":150.00", "\"deductionsTotal\":120.25", "\"netTotal\":29.75")
                .doesNotContain("\"closedAt\":null");
        assertThat(snapshot(closed.body())).contains("\"companyId\":", "\"year\":2026", "\"month\":11",
                "\"calculationVersion\":3", "\"Ajuste atualizado\"", "\"Desconto\"", "\"Colaborador A\"");
        assertThat(decimalField(snapshot(closed.body()), "earningsTotal")).isEqualByComparingTo("150.00");
        assertThat(decimalField(snapshot(closed.body()), "deductionsTotal")).isEqualByComparingTo("120.25");
        assertThat(decimalField(snapshot(closed.body()), "netTotal")).isEqualByComparingTo("29.75");
        assertStatus(send("POST", path + "/preview", null, adminToken), HttpStatus.CONFLICT);
        assertStatus(send("PUT", path + "/entries/" + earningId,
                entry(workerId, "PROVENTO", "Outro", "1.00"), adminToken), HttpStatus.CONFLICT);
        Worker renamedWorker = workers.findById(workerId).orElseThrow();
        renamedWorker.setFullName("Nome atualizado");
        workers.save(renamedWorker);
        HttpResponse<String> reloaded = send("GET", path, null, adminToken);
        assertStatus(reloaded, HttpStatus.OK);
        assertThat(snapshot(reloaded.body())).isEqualTo(snapshot(closed.body()));
        assertThat(snapshot(reloaded.body())).contains("\"workerName\":\"Colaborador A\"");
        assertThat(reloaded.body()).contains("\"workerName\":\"Nome atualizado\"");
    }

    @Test
    void deletingAnOpenEntryRecalculatesToZero() throws Exception {
        UUID payrollId = createPayroll(adminToken);
        String path = BASE + "/" + payrollId;
        HttpResponse<String> added = send("POST", path + "/entries",
                entry(workerId, "DESCONTO", "Ajuste", "0.01"), adminToken);
        assertStatus(added, HttpStatus.OK);
        HttpResponse<String> deleted = send("DELETE", path + "/entries/" + entryId(added.body()), null, adminToken);
        assertStatus(deleted, HttpStatus.OK);
        assertThat(deleted.body()).contains("\"entries\":[]", "\"netTotal\":0.00", "\"calculationVersion\":2");
    }

    @Test
    void enforcesAuthenticationRolesAndCompanyScopeIncludingAdmin() throws Exception {
        UUID payrollId = createPayroll(adminToken);
        String path = BASE + "/" + payrollId;
        assertStatus(send("GET", path, null, null), HttpStatus.UNAUTHORIZED);
        assertStatus(send("GET", path, null, "invalid"), HttpStatus.UNAUTHORIZED);
        assertStatus(send("GET", path, null, managerToken), HttpStatus.FORBIDDEN);
        assertStatus(send("GET", path, null, dpToken), HttpStatus.OK);
        assertStatus(send("GET", path, null, otherToken), HttpStatus.NOT_FOUND);
        assertStatus(send("GET", BASE + PERIOD_QUERY, null, otherToken), HttpStatus.NOT_FOUND);
        assertStatus(send("POST", path + "/preview", null, otherToken), HttpStatus.NOT_FOUND);
        assertStatus(send("POST", path + "/entries",
                entry(otherWorkerId, "PROVENTO", "Outro trabalhador", "1.00"), adminToken), HttpStatus.NOT_FOUND);
        assertStatus(send("POST", BASE, PERIOD, adminToken), HttpStatus.CONFLICT);
        assertStatus(send("POST", BASE, PERIOD, otherToken), HttpStatus.OK);
    }

    @Test
    void rejectsInvalidCompetencesAndEntries() throws Exception {
        assertStatus(send("POST", BASE, "{\"year\":2026,\"month\":13}", adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", BASE, "{\"year\":0,\"month\":1}", adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", BASE, "{\"year\":10000,\"month\":1}", adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=2026&month=0", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=10000&month=1", null, adminToken), HttpStatus.BAD_REQUEST);
        UUID payrollId = createPayroll(adminToken);
        String path = BASE + "/" + payrollId + "/entries";
        assertStatus(send("POST", path, entry(workerId, "PROVENTO", "Ajuste", "0"), adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", path, entry(workerId, "DESCONTO", "Ajuste", "-1.00"), adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", path, entry(workerId, "PROVENTO", "Ajuste", "1.001"), adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", path, entry(workerId, "PROVENTO", "Ajuste", "100000000000000000.00"), adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", path, entry(workerId, "PROVENTO", " ", "1.00"), adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", path, entry(workerId, "INVALIDO", "Ajuste", "1.00"), adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", path, "{\"workerId\":\"" + workerId + "\",\"description\":\"Ajuste\",\"amount\":1}",
                adminToken), HttpStatus.BAD_REQUEST);
    }

    @Test
    void mapsYearAndMonthAsIndependentPeriodValuesAtSupportedBoundaries() throws Exception {
        HttpResponse<String> created = send("POST", BASE, "{\"year\":9999,\"month\":12}", adminToken);
        assertStatus(created, HttpStatus.OK);
        UUID payrollId = id(created.body());
        assertThat(created.body()).contains("\"year\":9999", "\"month\":12");

        HttpResponse<String> fetched = send("GET", BASE + "?year=9999&month=12", null, adminToken);
        assertStatus(fetched, HttpStatus.OK);
        assertThat(id(fetched.body())).isEqualTo(payrollId);
        assertThat(fetched.body()).contains("\"year\":9999", "\"month\":12");
    }

    @Test
    void acceptsMaximumMonetaryAmountAndRejectsAnOverflowWithoutPersistingIt() throws Exception {
        UUID payrollId = createPayroll(adminToken);
        String path = BASE + "/" + payrollId;
        String maximum = "99999999999999999.99";

        HttpResponse<String> atLimit = send("POST", path + "/entries",
                entry(workerId, "PROVENTO", "Limite", maximum), adminToken);
        assertStatus(atLimit, HttpStatus.OK);
        assertThat(atLimit.body()).contains("\"earningsTotal\":" + maximum, "\"calculationVersion\":1");

        HttpResponse<String> overflow = send("POST", path + "/entries",
                entry(workerId, "PROVENTO", "Excedente", "0.01"), adminToken);
        assertStatus(overflow, HttpStatus.BAD_REQUEST);

        HttpResponse<String> unchanged = send("GET", path, null, adminToken);
        assertStatus(unchanged, HttpStatus.OK);
        assertThat(unchanged.body()).contains("\"earningsTotal\":" + maximum, "\"calculationVersion\":1");
        assertThat(unchanged.body()).doesNotContain("\"description\":\"Excedente\"");
    }

    @Test
    void cannotModifyEntryThroughAnotherPayroll() throws Exception {
        UUID firstId = createPayroll(adminToken);
        HttpResponse<String> added = send("POST", BASE + "/" + firstId + "/entries",
                entry(workerId, "PROVENTO", "Primeira folha", "1.00"), adminToken);
        assertStatus(added, HttpStatus.OK);
        UUID entryId = entryId(added.body());
        HttpResponse<String> second = send("POST", BASE, "{\"year\":2026,\"month\":12}", adminToken);
        assertStatus(second, HttpStatus.OK);
        String otherPath = BASE + "/" + id(second.body()) + "/entries/" + entryId;
        assertStatus(send("DELETE", otherPath, null, adminToken), HttpStatus.NOT_FOUND);
        assertStatus(send("PUT", otherPath, entry(workerId, "DESCONTO", "Outro", "1.00"), adminToken),
                HttpStatus.NOT_FOUND);
        HttpResponse<String> unchanged = send("GET", BASE + "/" + firstId, null, adminToken);
        assertStatus(unchanged, HttpStatus.OK);
        assertThat(unchanged.body()).contains("\"Primeira folha\"", "\"earningsTotal\":1.00");
    }

    private UUID createPayroll(String token) throws Exception {
        HttpResponse<String> response = send("POST", BASE, PERIOD, token);
        assertStatus(response, HttpStatus.OK);
        return id(response.body());
    }

    private void createUser(Company company, String email, UserRole role) {
        users.save(new UserAccount(company, email, passwordEncoder.encode(PASSWORD), true, Set.of(role)));
    }

    private Worker worker(Company company, String name, String cpf) {
        return new Worker(company, name, cpf, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, LocalDate.of(2024, 1, 1),
                new BigDecimal("5000.00"), null, null, false, null, 0, false, true);
    }

    private String login(String email) throws Exception {
        HttpResponse<String> response = send("POST", "/api/v1/auth/login",
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}", null);
        assertStatus(response, HttpStatus.OK);
        return field(response.body(), "accessToken");
    }

    private HttpResponse<String> send(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", MediaType.APPLICATION_JSON_VALUE);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String entry(UUID workerId, String type, String description, String amount) {
        return "{\"workerId\":\"" + workerId + "\",\"type\":\"" + type
                + "\",\"description\":\"" + description + "\",\"amount\":" + amount + "}";
    }

    private UUID id(String body) {
        return UUID.fromString(field(body, "id"));
    }

    private UUID entryId(String body) {
        Matcher matcher = Pattern.compile("\"entries\":\\[\\{\"id\":\"([^\"]+)\"").matcher(body);
        assertThat(matcher.find()).as(body).isTrue();
        return UUID.fromString(matcher.group(1));
    }

    private String field(String body, String name) {
        Matcher matcher = Pattern.compile("\"" + name + "\":\"([^\"]+)\"").matcher(body);
        assertThat(matcher.find()).as(body).isTrue();
        return matcher.group(1);
    }

    private String snapshot(String body) {
        int start = body.indexOf("\"snapshot\":");
        int end = body.indexOf(",\"simulationOnly\":", start);
        assertThat(start).isNotNegative();
        assertThat(end).isGreaterThan(start);
        return body.substring(start, end);
    }

    private BigDecimal decimalField(String body, String name) {
        Matcher matcher = Pattern.compile("\"" + name + "\":(-?[0-9]+(?:\\.[0-9]+)?)").matcher(body);
        assertThat(matcher.find()).as(body).isTrue();
        return new BigDecimal(matcher.group(1));
    }

    private void assertStatus(HttpResponse<String> response, HttpStatus status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status.value());
    }
}
