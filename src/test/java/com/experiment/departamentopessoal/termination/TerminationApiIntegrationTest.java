package com.experiment.departamentopessoal.termination;

import com.experiment.departamentopessoal.auth.domain.UserAccount;
import com.experiment.departamentopessoal.auth.domain.UserAccountRepository;
import com.experiment.departamentopessoal.auth.domain.UserRole;
import com.experiment.departamentopessoal.company.domain.Company;
import com.experiment.departamentopessoal.company.domain.CompanyRepository;
import com.experiment.departamentopessoal.worker.domain.Worker;
import com.experiment.departamentopessoal.worker.domain.WorkerRepository;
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
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class TerminationApiIntegrationTest {
    private static final String BASE = "/api/v1/terminations";
    private static final String PASSWORD = "termination-test-password";
    private static final String TERMINATION_DATE = "2026-11-30";
    private static final String TERMINATION_TYPE = "DISPENSA_SEM_JUSTA_CAUSA";

    @Value("${local.server.port}")
    private int port;
    @Autowired private CompanyRepository companies;
    @Autowired private WorkerRepository workers;
    @Autowired private UserAccountRepository users;
    @Autowired private PasswordEncoder passwordEncoder;

    private final HttpClient client = HttpClient.newHttpClient();
    private UUID companyWorkerId;
    private UUID secondCompanyWorkerId;
    private UUID companyId;
    private String adminToken;
    private String dpToken;
    private String otherCompanyToken;
    private String managerToken;

    @BeforeEach
    void setUp() throws Exception {
        // The test profile uses an in-memory create-drop database. Keep each fixture isolated
        // with fresh companies and reserved .test accounts; no real personal data is used.
        Company company = companies.save(new Company("Empresa simulada", null, true));
        Company otherCompany = companies.save(new Company("Outra empresa simulada", null, true));
        companyId = company.getId();
        companyWorkerId = workers.save(worker(company, "Pessoa de teste A", "90000000001", true)).getId();
        secondCompanyWorkerId = workers.save(worker(otherCompany, "Pessoa de teste B", "90000000002", true)).getId();

        String suffix = UUID.randomUUID().toString();
        String adminEmail = "termination-admin-" + suffix + "@example.test";
        String dpEmail = "termination-dp-" + suffix + "@example.test";
        String otherEmail = "termination-other-" + suffix + "@example.test";
        String managerEmail = "termination-manager-" + suffix + "@example.test";
        createUser(company, adminEmail, UserRole.ADMIN);
        createUser(company, dpEmail, UserRole.DP);
        createUser(otherCompany, otherEmail, UserRole.ADMIN);
        createUser(company, managerEmail, UserRole.GESTOR);
        adminToken = login(adminEmail);
        dpToken = login(dpEmail);
        otherCompanyToken = login(otherEmail);
        managerToken = login(managerEmail);
    }

    @Test
    void calculatesEveryContractedRubricWithHalfUpRoundingAndAllowsNegativeNet() throws Exception {
        // Salary in the request deliberately differs from the worker record: calculations
        // are driven by referenceSalary, not by an implicit payroll or worker salary lookup.
        HttpResponse<String> created = send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "10.00", 1, 1, 1, 1, 1, "0.09", "4.00"), adminToken);
        assertStatus(created, HttpStatus.OK);

        assertThat(created.body()).contains(
                "\"saldoSalario\":0.33",
                "\"decimoTerceiro\":0.83",
                "\"feriasProporcionais\":0.83",
                "\"adicionalFeriasProporcionais\":0.28",
                "\"feriasAbono\":0.33",
                "\"adicionalFeriasAbono\":0.11",
                "\"avisoIndenizado\":0.33",
                "\"earningsTotal\":3.13",
                "\"deductionsTotal\":4.00",
                "\"netTotal\":-0.87",
                "\"status\":\"ABERTA\"",
                "\"calculationVersion\":",
                "\"simulationOnly\":true",
                "\"disclaimer\":");
    }

    @Test
    void roundsHalfCentAwayFromZeroAtTwoDecimalPlaces() throws Exception {
        HttpResponse<String> response = send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                "PEDIDO_DE_DEMISSAO", "0.01", 15, 0, 0, 15, 0, "0.00", "0.00"), adminToken);
        assertStatus(response, HttpStatus.OK);
        assertThat(response.body()).contains("\"saldoSalario\":0.01", "\"feriasAbono\":0.01",
                "\"earningsTotal\":0.02", "\"netTotal\":0.02");
    }

    @Test
    void acceptsEveryTerminationTypeInTheContract() throws Exception {
        for (String type : new String[]{"DISPENSA_SEM_JUSTA_CAUSA", "PEDIDO_DE_DEMISSAO",
                "JUSTA_CAUSA", "ACORDO_MUTUO", "TERMINO_DE_CONTRATO"}) {
            HttpResponse<String> created = send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                    type, "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken);
            assertStatus(created, HttpStatus.OK);
            assertThat(created.body()).contains("\"terminationType\":\"" + type + "\"");
            assertStatus(send("POST", BASE + "/" + id(created.body()) + "/close", null, adminToken),
                    HttpStatus.OK);
        }
    }

    @Test
    void validatesRequiredFieldsRangesScaleDatesAndDecimal19TotalLimit() throws Exception {
        String valid = request(companyWorkerId, TERMINATION_DATE, TERMINATION_TYPE,
                "5000.00", 30, 12, 12, 30, 90, "0.00", "0.00");
        HttpResponse<String> boundaryValues = send("POST", BASE, valid, adminToken);
        assertStatus(boundaryValues, HttpStatus.OK);
        assertStatus(send("POST", BASE + "/" + id(boundaryValues.body()) + "/close", null, adminToken),
                HttpStatus.OK);

        assertStatus(send("POST", BASE, "{}", adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", BASE, request(companyWorkerId, "2023-12-31", TERMINATION_TYPE,
                "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("POST", BASE, request(companyWorkerId, TERMINATION_DATE, "INVALIDO",
                "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken), HttpStatus.BAD_REQUEST);

        assertInvalidRequest(companyWorkerId, "0.00", 0, 0, 0, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "-1.00", 0, 0, 0, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.001", 0, 0, 0, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", -1, 0, 0, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 31, 0, 0, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, -1, 0, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 13, 0, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 0, 13, 0, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 0, 0, 31, 0, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 0, 0, 0, 91, "0.00", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 0, 0, 0, 0, "-0.01", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 0, 0, 0, 0, "0.001", "0.00");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 0, 0, 0, 0, "0.00", "-0.01");
        assertInvalidRequest(companyWorkerId, "1.00", 0, 0, 0, 0, 0, "0.00", "0.001");

        String maximum = "99999999999999999.99";
        HttpResponse<String> atLimit = send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "1.00", 0, 0, 0, 0, 0, maximum, "0.00"), adminToken);
        assertStatus(atLimit, HttpStatus.OK);
        assertThat(atLimit.body()).contains("\"earningsTotal\":" + maximum);
        UUID id = id(atLimit.body());

        HttpResponse<String> overflow = send("PUT", BASE + "/" + id, request(companyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "1.00", 1, 0, 0, 0, 0, maximum, "0.01"), adminToken);
        assertStatus(overflow, HttpStatus.BAD_REQUEST);
        HttpResponse<String> unchanged = send("GET", BASE + "/" + id, null, adminToken);
        assertStatus(unchanged, HttpStatus.OK);
        assertThat(decimal(unchanged.body(), "earningsTotal")).isEqualByComparingTo(maximum);
        assertThat(decimal(unchanged.body(), "otherEarnings")).isEqualByComparingTo(maximum);
    }

    @Test
    void supportsListFilteringAndLifecycleSnapshotWithoutChangingWorkerActiveState() throws Exception {
        HttpResponse<String> first = send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "5000.00", 15, 6, 6, 10, 30, "20.00", "5.00"), dpToken);
        assertStatus(first, HttpStatus.OK);
        UUID firstId = id(first.body());
        String firstPath = BASE + "/" + firstId;
        BigDecimal originalTotal = decimal(first.body(), "earningsTotal");
        BigDecimal originalNet = decimal(first.body(), "netTotal");
        UUID anotherWorkerId = workers.save(worker(companies.findById(companyId).orElseThrow(),
                "Pessoa de teste para filtro", "90000000004", true)).getId();
        HttpResponse<String> anotherWorkerTermination = send("POST", BASE, request(anotherWorkerId,
                TERMINATION_DATE, TERMINATION_TYPE, "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken);
        assertStatus(anotherWorkerTermination, HttpStatus.OK);

        HttpResponse<String> unfiltered = send("GET", BASE, null, adminToken);
        assertStatus(unfiltered, HttpStatus.OK);
        assertThat(unfiltered.body()).contains("\"content\":[", "\"page\":0", "\"size\":20",
                "\"totalElements\":2", "\"totalPages\":1");
        HttpResponse<String> filtered = send("GET", BASE + "?workerId=" + companyWorkerId, null, adminToken);
        assertStatus(filtered, HttpStatus.OK);
        assertThat(filtered.body()).contains("\"content\":[", "\"page\":0", "\"size\":20",
                        "\"totalElements\":1", "\"totalPages\":1", firstId.toString())
                .doesNotContain(id(anotherWorkerTermination.body()).toString());

        HttpResponse<String> updated = send("PUT", firstPath, request(companyWorkerId, TERMINATION_DATE,
                "ACORDO_MUTUO", "6000.00", 10, 3, 4, 5, 15, "10.00", "2.00"), adminToken);
        assertStatus(updated, HttpStatus.OK);
        assertThat(decimal(updated.body(), "referenceSalary")).isEqualByComparingTo("6000.00");
        assertThat(updated.body()).contains("\"status\":\"ABERTA\"");

        HttpResponse<String> closed = send("POST", firstPath + "/close", null, dpToken);
        assertStatus(closed, HttpStatus.OK);
        assertThat(closed.body()).contains("\"status\":\"FECHADA\"", "\"snapshot\":{",
                "\"simulationOnly\":true");
        BigDecimal closedTotal = decimal(closed.body(), "earningsTotal");
        BigDecimal closedNet = decimal(closed.body(), "netTotal");
        String closedSnapshot = snapshot(closed.body());
        assertThat(decimal(closedSnapshot, "earningsTotal")).isEqualTo(closedTotal);
        assertThat(decimal(closedSnapshot, "netTotal")).isEqualTo(closedNet);
        assertThat(closedTotal).isNotEqualTo(originalTotal);
        assertThat(closedNet).isNotEqualTo(originalNet);

        assertStatus(send("PUT", firstPath, request(companyWorkerId, TERMINATION_DATE, TERMINATION_TYPE,
                "7000.00", 1, 1, 1, 1, 1, "0.00", "0.00"), adminToken), HttpStatus.CONFLICT);
        HttpResponse<String> reloaded = send("GET", firstPath, null, adminToken);
        assertStatus(reloaded, HttpStatus.OK);
        assertThat(decimal(reloaded.body(), "earningsTotal")).isEqualTo(closedTotal);
        assertThat(decimal(reloaded.body(), "netTotal")).isEqualTo(closedNet);
        assertThat(snapshot(reloaded.body())).isEqualTo(closedSnapshot);
        assertThat(workers.findById(companyWorkerId).orElseThrow().isActive()).isTrue();

        // Closing releases the one-open-simulation constraint while retaining history.
        HttpResponse<String> subsequent = send("POST", BASE, request(companyWorkerId, "2026-12-01",
                "TERMINO_DE_CONTRATO", "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken);
        assertStatus(subsequent, HttpStatus.OK);
        assertThat(id(subsequent.body())).isNotEqualTo(firstId);
        HttpResponse<String> workerHistory = send("GET", BASE + "?workerId=" + companyWorkerId,
                null, adminToken);
        assertStatus(workerHistory, HttpStatus.OK);
        assertThat(workerHistory.body()).contains("\"content\":[", "\"totalElements\":2",
                firstId.toString(), id(subsequent.body()).toString());
    }

    @Test
    void paginatesListWithContractedDefaultsAndMetadata() throws Exception {
        UUID firstId = createAndClose(companyWorkerId, "2026-11-30");
        UUID sameCompanyWorkerId = workers.save(worker(companies.findById(companyId).orElseThrow(),
                "Pessoa de teste para segunda página", "90000000006", true)).getId();
        UUID secondId = createAndClose(sameCompanyWorkerId, "2026-11-30");
        UUID thirdWorkerId = workers.save(worker(companies.findById(companyId).orElseThrow(),
                "Pessoa de teste para paginação", "90000000005", true)).getId();
        UUID thirdId = createAndClose(thirdWorkerId, "2026-11-30");

        HttpResponse<String> firstPage = send("GET", BASE + "?page=0&size=2", null, adminToken);
        assertStatus(firstPage, HttpStatus.OK);
        assertThat(firstPage.body()).contains("\"page\":0", "\"size\":2", "\"totalElements\":3",
                "\"totalPages\":2", "\"content\":[");

        HttpResponse<String> secondPage = send("GET", BASE + "?page=1&size=2", null, adminToken);
        assertStatus(secondPage, HttpStatus.OK);
        assertThat(secondPage.body()).contains("\"page\":1", "\"size\":2", "\"totalElements\":3",
                "\"totalPages\":2", "\"content\":[");
        Set<UUID> allIds = Set.of(firstId, secondId, thirdId);
        Set<UUID> firstPageIds = listedIds(firstPage.body(), allIds);
        Set<UUID> secondPageIds = listedIds(secondPage.body(), allIds);
        assertThat(firstPageIds).hasSize(2);
        assertThat(secondPageIds).hasSize(1);
        assertThat(firstPageIds).doesNotContainAnyElementsOf(secondPageIds);
        firstPageIds.addAll(secondPageIds);
        assertThat(firstPageIds).isEqualTo(allIds);

        HttpResponse<String> defaults = send("GET", BASE, null, adminToken);
        assertStatus(defaults, HttpStatus.OK);
        assertThat(defaults.body()).contains("\"page\":0", "\"size\":20", "\"totalElements\":3",
                "\"totalPages\":1");
    }

    @Test
    void rejectsInvalidPaginationParameters() throws Exception {
        assertStatus(send("GET", BASE + "?page=-1", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?size=0", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?size=101", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?page=2147483647&size=100", null, adminToken),
                HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?page=not-a-number", null, adminToken), HttpStatus.BAD_REQUEST);
        assertStatus(send("GET", BASE + "?size=not-a-number", null, adminToken), HttpStatus.BAD_REQUEST);
    }

    @Test
    void enforcesAuthenticationRolesAndTenantIsolationForResourcesAndWorkers() throws Exception {
        HttpResponse<String> created = send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken);
        assertStatus(created, HttpStatus.OK);
        UUID id = id(created.body());
        String path = BASE + "/" + id;

        assertStatus(send("GET", path, null, null), HttpStatus.UNAUTHORIZED);
        assertStatus(send("GET", path, null, "invalid-token"), HttpStatus.UNAUTHORIZED);
        assertStatus(send("GET", path, null, managerToken), HttpStatus.FORBIDDEN);
        assertStatus(send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), managerToken),
                HttpStatus.FORBIDDEN);
        assertStatus(send("GET", path, null, dpToken), HttpStatus.OK);
        assertStatus(send("GET", path, null, otherCompanyToken), HttpStatus.NOT_FOUND);
        assertStatus(send("GET", BASE + "?workerId=" + companyWorkerId, null, otherCompanyToken),
                HttpStatus.NOT_FOUND);
        assertStatus(send("POST", BASE, request(secondCompanyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken),
                HttpStatus.NOT_FOUND);
        assertStatus(send("PUT", path, request(secondCompanyWorkerId, TERMINATION_DATE, TERMINATION_TYPE,
                "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken), HttpStatus.NOT_FOUND);
        assertStatus(send("GET", BASE + "/" + UUID.randomUUID(), null, adminToken), HttpStatus.NOT_FOUND);
    }

    @Test
    void rejectsAnotherOpenSimulationForSameWorkerButNotForAnotherWorker() throws Exception {
        HttpResponse<String> first = send("POST", BASE, request(companyWorkerId, TERMINATION_DATE,
                TERMINATION_TYPE, "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken);
        assertStatus(first, HttpStatus.OK);
        assertStatus(send("POST", BASE, request(companyWorkerId, TERMINATION_DATE, TERMINATION_TYPE,
                "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), dpToken), HttpStatus.CONFLICT);

        HttpResponse<String> otherWorker = send("POST", BASE, request(
                workers.save(worker(companies.findById(companyId).orElseThrow(),
                        "Pessoa de teste C", "90000000003", true)).getId(),
                TERMINATION_DATE, TERMINATION_TYPE, "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken);
        assertStatus(otherWorker, HttpStatus.OK);
    }

    private void assertInvalidRequest(UUID workerId, String salary, int workedDays, int thirteenthMonths,
                                      int vacationMonths, int vacationDays, int noticeDays,
                                      String otherEarnings, String otherDeductions) throws Exception {
        HttpResponse<String> response = send("POST", BASE, request(workerId, TERMINATION_DATE, TERMINATION_TYPE,
                salary, workedDays, thirteenthMonths, vacationMonths, vacationDays, noticeDays,
                otherEarnings, otherDeductions), adminToken);
        assertStatus(response, HttpStatus.BAD_REQUEST);
    }

    private UUID createAndClose(UUID workerId, String date) throws Exception {
        HttpResponse<String> created = send("POST", BASE, request(workerId, date, TERMINATION_TYPE,
                "5000.00", 0, 0, 0, 0, 0, "0.00", "0.00"), adminToken);
        assertStatus(created, HttpStatus.OK);
        UUID id = id(created.body());
        assertStatus(send("POST", BASE + "/" + id + "/close", null, adminToken), HttpStatus.OK);
        return id;
    }

    private void createUser(Company company, String email, UserRole role) {
        users.save(new UserAccount(company, email, passwordEncoder.encode(PASSWORD), true, Set.of(role)));
    }

    private Worker worker(Company company, String name, String cpf, boolean active) {
        return new Worker(company, name, cpf, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, LocalDate.of(2024, 1, 1),
                new BigDecimal("5000.00"), null, null, false, null, 0, false, active);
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

    private String request(UUID workerId, String date, String type, String referenceSalary, int workedDays,
                           int thirteenthMonths, int vacationMonths, int vacationDays, int noticeDays,
                           String otherEarnings, String otherDeductions) {
        return "{\"workerId\":\"" + workerId + "\",\"terminationDate\":\"" + date
                + "\",\"terminationType\":\"" + type + "\",\"referenceSalary\":" + referenceSalary
                + ",\"workedDays\":" + workedDays + ",\"thirteenthMonths\":" + thirteenthMonths
                + ",\"vacationMonths\":" + vacationMonths + ",\"vacationDays\":" + vacationDays
                + ",\"noticeDays\":" + noticeDays + ",\"otherEarnings\":" + otherEarnings
                + ",\"otherDeductions\":" + otherDeductions + "}";
    }

    private UUID id(String body) {
        return UUID.fromString(field(body, "id"));
    }

    private String field(String body, String name) {
        Matcher matcher = Pattern.compile("\"" + name + "\":\"([^\"]+)\"").matcher(body);
        assertThat(matcher.find()).as(body).isTrue();
        return matcher.group(1);
    }

    private BigDecimal decimal(String body, String name) {
        Matcher matcher = Pattern.compile("\"" + name + "\":(-?[0-9]+(?:\\.[0-9]+)?)").matcher(body);
        assertThat(matcher.find()).as(body).isTrue();
        return new BigDecimal(matcher.group(1));
    }

    private String snapshot(String body) {
        int start = body.indexOf("\"snapshot\":");
        int end = body.indexOf(",\"simulationOnly\":", start);
        assertThat(start).isNotNegative();
        assertThat(end).isGreaterThan(start);
        return body.substring(start, end);
    }

    private Set<UUID> listedIds(String body, Set<UUID> candidates) {
        Set<UUID> matches = new HashSet<>();
        for (UUID candidate : candidates) {
            if (body.contains("\"id\":\"" + candidate + "\"")) {
                matches.add(candidate);
            }
        }
        return matches;
    }

    private void assertStatus(HttpResponse<String> response, HttpStatus status) {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(status.value());
    }
}
