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
import java.util.ArrayList;
import java.util.List;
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
    private UUID otherCompanyId;
    private String adminToken;
    private String dpToken;
    private String otherToken;
    private String managerToken;

    @BeforeEach
    void setUp() throws Exception {
        cleanUp();
        Company company = companies.save(new Company("Empresa A", null, true));
        Company other = companies.save(new Company("Empresa B", null, true));
        otherCompanyId = other.getId();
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
    void returnsAnnualHistoryAsPagedCompanyScopedSummariesInDescendingMonthOrder() throws Exception {
        UUID openId = createPayroll(adminToken, 2026, 1);
        UUID previewId = createPayrollWithStatus(adminToken, 2026, 2, "PREVIA");
        UUID checkedId = createPayrollWithStatus(adminToken, 2026, 3, "CONFERIDA");
        UUID closedId = createPayrollWithStatus(adminToken, 2026, 4, "FECHADA");
        UUID previousYearId = createPayroll(adminToken, 2025, 12);
        UUID otherCompanyPayrollId = createPayroll(otherToken, 2026, 12);

        assertStatus(send("GET", BASE + "?year=2026", null, null), HttpStatus.UNAUTHORIZED);
        assertStatus(send("GET", BASE + "?year=2026", null, managerToken), HttpStatus.FORBIDDEN);

        HttpResponse<String> firstPage = send("GET", BASE + "?year=2026&page=0&size=2", null, adminToken);
        assertStatus(firstPage, HttpStatus.OK);
        assertThat(firstPage.body()).contains("\"page\":0", "\"size\":2", "\"totalElements\":4",
                "\"totalPages\":2", "\"content\":[",
                "\"status\":\"FECHADA\"", "\"status\":\"CONFERIDA\"",
                closedId.toString(), checkedId.toString());
        assertThat(firstPage.body().indexOf(closedId.toString()))
                .isLessThan(firstPage.body().indexOf(checkedId.toString()));
        assertThat(firstPage.body()).doesNotContain(openId.toString(), previewId.toString(),
                previousYearId.toString(), otherCompanyPayrollId.toString(), "\"entries\"", "\"snapshot\"");

        HttpResponse<String> secondPage = send("GET", BASE + "?year=2026&page=1&size=2", null, adminToken);
        assertStatus(secondPage, HttpStatus.OK);
        assertThat(secondPage.body()).contains("\"page\":1", "\"size\":2", "\"totalElements\":4",
                "\"totalPages\":2", "\"status\":\"PREVIA\"",
                "\"status\":\"ABERTA\"");
        assertThat(secondPage.body().indexOf(previewId.toString()))
                .isLessThan(secondPage.body().indexOf(openId.toString()));
        assertThat(secondPage.body()).doesNotContain(closedId.toString(), checkedId.toString(),
                previousYearId.toString(), otherCompanyPayrollId.toString(), "\"entries\"", "\"snapshot\"");

        HttpResponse<String> defaults = send("GET", BASE + "?year=2026", null, adminToken);
        assertStatus(defaults, HttpStatus.OK);
        assertThat(defaults.body()).contains("\"page\":0", "\"size\":20", "\"totalElements\":4",
                "\"totalPages\":1");
        assertThat(defaults.body()).doesNotContain(previousYearId.toString(), otherCompanyPayrollId.toString(),
                "\"entries\"", "\"snapshot\"");
        assertThat(monthsInContent(defaults.body())).containsExactly(4, 3, 2, 1);

        HttpResponse<String> maximumSize = send("GET", BASE + "?year=2026&size=100", null, adminToken);
        assertStatus(maximumSize, HttpStatus.OK);
        assertThat(maximumSize.body()).contains("\"page\":0", "\"size\":100", "\"totalElements\":4");

        HttpResponse<String> clampedSize = send("GET", BASE + "?year=2026&size=101", null, adminToken);
        assertStatus(clampedSize, HttpStatus.OK);
        assertThat(clampedSize.body()).contains("\"page\":0", "\"size\":100", "\"totalElements\":4");

        HttpResponse<String> noResultsPage = send("GET", BASE + "?year=2026&page=2&size=2", null, adminToken);
        assertStatus(noResultsPage, HttpStatus.OK);
        assertThat(noResultsPage.body()).contains("\"page\":2", "\"size\":2", "\"totalElements\":4",
                "\"content\":[]");

        HttpResponse<String> otherTenant = send("GET", BASE + "?year=2026", null, otherToken);
        assertStatus(otherTenant, HttpStatus.OK);
        assertThat(otherTenant.body()).contains("\"totalElements\":1", otherCompanyPayrollId.toString());
        assertThat(otherTenant.body()).doesNotContain(openId.toString(), previewId.toString(),
                checkedId.toString(), closedId.toString(), previousYearId.toString());

        HttpResponse<String> attemptedTenantOverride = send("GET",
                BASE + "?year=2026&companyId=" + otherCompanyId, null, adminToken);
        assertStatus(attemptedTenantOverride, HttpStatus.OK);
        assertThat(attemptedTenantOverride.body()).contains("\"totalElements\":4", closedId.toString());
        assertThat(attemptedTenantOverride.body()).doesNotContain(otherCompanyPayrollId.toString());
    }

    @Test
    void filtersAnnualHistoryByEachSupportedStatusAndRejectsUnknownStatus() throws Exception {
        UUID openId = createPayroll(adminToken, 2026, 1);
        UUID previewId = createPayrollWithStatus(adminToken, 2026, 2, "PREVIA");
        UUID checkedId = createPayrollWithStatus(adminToken, 2026, 3, "CONFERIDA");
        UUID closedId = createPayrollWithStatus(adminToken, 2026, 4, "FECHADA");
        UUID otherCompanyPayrollId = createPayroll(otherToken, 2026, 12);

        for (String status : new String[]{"ABERTA", "PREVIA", "CONFERIDA", "FECHADA"}) {
            HttpResponse<String> response = send("GET", BASE + "?year=2026&status=" + status,
                    null, adminToken);
            assertStatus(response, HttpStatus.OK);
            assertThat(response.body()).contains("\"totalElements\":1", "\"status\":\"" + status + "\"");
            assertThat(response.body()).doesNotContain("\"entries\"", "\"snapshot\"",
                    otherCompanyPayrollId.toString());
            UUID expectedId = switch (status) {
                case "ABERTA" -> openId;
                case "PREVIA" -> previewId;
                case "CONFERIDA" -> checkedId;
                case "FECHADA" -> closedId;
                default -> throw new IllegalStateException("Status esperado no teste");
            };
            assertThat(response.body()).contains(expectedId.toString());
        }

        assertStatus(send("GET", BASE + "?year=2026&status=INVALIDO", null, adminToken),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    void validatesAnnualHistoryYearAndPaginationParameters() throws Exception {
        createPayroll(adminToken, 2026, 1);

        assertStatus(send("GET", BASE, null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?month=1", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=0", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=10000", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=not-a-number", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=2026&month=1&status=ABERTA", null, adminToken),
                HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=2026&page=-1", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=2026&page=not-a-number", null, adminToken),
                HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=2026&size=0", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?year=2026&size=not-a-number", null, adminToken),
                HttpStatus.BAD_REQUEST);
    }

    @Test
    void yearAndMonthStillReturnTheCompletePayrollIncludingEntriesAndSnapshot() throws Exception {
        HttpResponse<String> created = send("POST", BASE, PERIOD, adminToken);
        assertStatus(created, HttpStatus.OK);
        UUID payrollId = id(created.body());
        HttpResponse<String> added = send("POST", BASE + "/" + payrollId + "/entries",
                entry(workerId, "PROVENTO", "Rubrica de teste", "12.34"), adminToken);
        assertStatus(added, HttpStatus.OK);
        assertStatus(send("POST", BASE + "/" + payrollId + "/preview", null, adminToken), HttpStatus.OK);
        assertStatus(send("POST", BASE + "/" + payrollId + "/check", null, adminToken), HttpStatus.OK);
        assertStatus(send("POST", BASE + "/" + payrollId + "/close", null, adminToken), HttpStatus.OK);

        HttpResponse<String> fetched = send("GET", BASE + PERIOD_QUERY, null, adminToken);
        assertStatus(fetched, HttpStatus.OK);
        assertThat(fetched.body()).contains("\"id\":\"" + payrollId + "\"",
                "\"year\":2026", "\"month\":11", "\"status\":\"FECHADA\"",
                "\"entries\":[", "\"description\":\"Rubrica de teste\"",
                "\"snapshot\":{", "\"calculationVersion\":1", "\"simulationOnly\":true");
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

    private UUID createPayroll(String token, int year, int month) throws Exception {
        HttpResponse<String> response = send("POST", BASE,
                "{\"year\":" + year + ",\"month\":" + month + "}", token);
        assertStatus(response, HttpStatus.OK);
        return id(response.body());
    }

    private UUID createPayrollWithStatus(String token, int year, int month, String status) throws Exception {
        UUID payrollId = createPayroll(token, year, month);
        String path = BASE + "/" + payrollId;
        if ("PREVIA".equals(status) || "CONFERIDA".equals(status) || "FECHADA".equals(status)) {
            assertStatus(send("POST", path + "/preview", null, token), HttpStatus.OK);
        }
        if ("CONFERIDA".equals(status) || "FECHADA".equals(status)) {
            assertStatus(send("POST", path + "/check", null, token), HttpStatus.OK);
        }
        if ("FECHADA".equals(status)) {
            assertStatus(send("POST", path + "/close", null, token), HttpStatus.OK);
        }
        return payrollId;
    }

    private List<Integer> monthsInContent(String body) {
        int contentStart = body.indexOf("\"content\":[");
        int contentEnd = body.indexOf("]", contentStart);
        assertThat(contentStart).isNotNegative();
        assertThat(contentEnd).isGreaterThan(contentStart);
        Matcher matcher = Pattern.compile("\"month\":([0-9]+)")
                .matcher(body.substring(contentStart, contentEnd));
        List<Integer> months = new ArrayList<>();
        while (matcher.find()) {
            months.add(Integer.parseInt(matcher.group(1)));
        }
        return months;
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
