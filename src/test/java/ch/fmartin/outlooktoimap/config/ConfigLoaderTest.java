package ch.fmartin.outlooktoimap.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import ch.fmartin.outlooktoimap.config.Config.Security;
import ch.fmartin.outlooktoimap.files.PrivateFiles;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

class ConfigLoaderTest {

    @TempDir
    Path directory;

    @BeforeEach
    void passwordFile() throws IOException {
        Files.writeString(directory.resolve("fastmail-password"), "secret\n");
    }

    @Test
    void loadsTheShippedExampleWithItsRelativePasswordFile() throws IOException {
        Path file = Files.copy(Path.of("examples", "config.yaml"), directory.resolve("config.yaml"));
        Path password = directory.resolve("secrets/fastmail-app-password");
        PrivateFiles.createDirectories(password.getParent());
        Files.createFile(password);
        PrivateFiles.restrict(password);
        Files.writeString(password, "example-only\n");

        Config config = ConfigLoader.load(file, java.util.Map.of());

        assertThat(config.accounts()).extracting(Config.Account::name).containsExactly("hotmail", "live");
        assertThat(config.accounts()).flatExtracting(Config.Account::folders).containsExactly(
                new Config.FolderMapping("junkemail", "fastmail", "Outlook Junk", false),
                new Config.FolderMapping("junkemail", "fastmail", "Live Junk", false));
        assertThat(config.destinations()).containsOnlyKeys("fastmail");
        Config.Destination fastmail = config.destinations().get("fastmail");
        assertThat(fastmail.passwordFile()).isEqualTo(password);
        assertThat(fastmail.security()).isEqualTo(Security.TLS);
        assertThat(fastmail.port()).isEqualTo(993);
        assertThat(config.pollInterval()).isEqualTo(Duration.ofHours(1));
        assertThat(config.microsoft().tenant()).isEqualTo("consumers");
        assertThat(config.database().url()).isEqualTo("jdbc:sqlite:" + directory.resolve("data/outlook-to-imap.db"));
    }

    @Test
    void appliesDefaults() throws IOException {
        Config config = load("""
                microsoft:
                  clientId: 11111111-2222-3333-4444-555555555555
                destinations:
                  fastmail:
                    host: imap.fastmail.com
                    username: me@fastmail.test
                    passwordFile: fastmail-password
                accounts:
                  - name: hotmail
                    email: me@hotmail.test
                    folders:
                      - source: junkemail
                        destination: fastmail
                        folder: Outlook Junk
                """);

        assertThat(config.pollInterval()).isEqualTo(Duration.ofHours(1));
        assertThat(config.microsoft().tenant()).isEqualTo("consumers");
        assertThat(config.stateDirectory()).isEqualTo(directory.resolve("data"));
        assertThat(config.database().url()).isEqualTo("jdbc:sqlite:" + directory.resolve("data/outlook-to-imap.db"));
        assertThat(config.monitoring().healthPort()).isEqualTo(8080);
        assertThat(config.monitoring().healthBindAddress()).isEqualTo("127.0.0.1");
        assertThat(config.monitoring().heartbeatUrl()).isNull();
        Config.Destination fastmail = config.destinations().get("fastmail");
        assertThat(fastmail.security()).isEqualTo(Security.TLS);
        assertThat(fastmail.port()).isEqualTo(993);
        assertThat(fastmail.passwordFile()).isEqualTo(directory.resolve("fastmail-password"));
        Config.Account account = config.accounts().getFirst();
        assertThat(account.clientId()).isEqualTo("11111111-2222-3333-4444-555555555555");
        assertThat(account.tenant()).isEqualTo("consumers");
        assertThat(account.folders().getFirst().removeSourceAfterSync()).isFalse();
        assertThat(account.graphScopes()).containsExactly("https://graph.microsoft.com/Mail.Read");
    }

    @Test
    void readsEverySetting() throws IOException {
        Files.writeString(directory.resolve("db-password"), "pg\n");
        Config config = load("""
                microsoft:
                  clientId: shared-app
                  tenant: organizations
                stateDirectory: /var/lib/outlook-to-imap
                database:
                  url: jdbc:postgresql://db.internal/outlook
                  username: outlook
                  passwordFile: db-password
                pollInterval: PT15M
                monitoring:
                  healthPort: 0
                  healthBindAddress: 0.0.0.0
                  heartbeatUrl: https://hc-ping.com/uuid
                destinations:
                  fastmail:
                    host: imap.fastmail.com
                    username: me@fastmail.test
                    passwordFile: fastmail-password
                  dovecot:
                    host: mail.example.test
                    security: starttls
                    username: me
                    passwordFile: fastmail-password
                accounts:
                  - name: hotmail
                    email: me@hotmail.test
                    clientId: own-app
                    folders:
                      - source: junkemail
                        destination: fastmail
                        folder: Outlook Junk
                        removeSourceAfterSync: true
                      - source: Projects/2026
                        destination: dovecot
                        folder: Archive/Projects
                """);

        assertThat(config.pollInterval()).isEqualTo(Duration.ofMinutes(15));
        assertThat(config.stateDirectory()).isEqualTo(Path.of("/var/lib/outlook-to-imap"));
        assertThat(config.database().username()).isEqualTo("outlook");
        assertThat(config.monitoring().healthPort()).isZero();
        assertThat(config.monitoring().healthBindAddress()).isEqualTo("0.0.0.0");
        assertThat(config.destinations().get("dovecot").port()).isEqualTo(143);
        assertThat(config.destinations().get("dovecot").security()).isEqualTo(Security.STARTTLS);
        Config.Account account = config.accounts().getFirst();
        assertThat(account.clientId()).isEqualTo("own-app");
        assertThat(account.tenant()).isEqualTo("organizations");
        assertThat(account.removesSource()).isTrue();
        assertThat(account.graphScopes()).containsExactly("https://graph.microsoft.com/Mail.ReadWrite");
    }

    @Test
    void reportsEmptyAndMalformedYamlWithTheFileName() {
        for (String yaml : new String[] {"", "accounts: ["}) {
            assertThatThrownBy(() -> load(yaml))
                    .isInstanceOfSatisfying(ConfigException.class, e -> assertThat(e.problems())
                            .singleElement().asString().startsWith(directory.resolve("config.yaml") + ": "));
        }
        assertThatThrownBy(() -> load("null"))
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("config.yaml is empty");
    }

    @Test
    void checksBothEndsOfTheHealthPortRange() throws IOException {
        for (int port : new int[] {-1, 65536}) {
            assertThatThrownBy(() -> load(minimal("monitoring:\n  healthPort: " + port + "\n")))
                    .isInstanceOfSatisfying(ConfigException.class, e -> assertThat(e.problems()).containsExactly(
                            "monitoring.healthPort must be between 0 and 65535, got " + port));
        }
        assertThat(load(minimal("monitoring:\n  healthPort: 65535\n")).monitoring().healthPort()).isEqualTo(65535);
    }

    @Test
    void reportsMissingAndEmptySections() {
        for (String yaml : new String[] {"{}", "destinations: {}\naccounts: []"}) {
            assertThatThrownBy(() -> load(yaml))
                    .isInstanceOfSatisfying(ConfigException.class, e -> assertThat(e.problems()).containsExactlyInAnyOrder(
                            "destinations must name at least one IMAP server",
                            "accounts must list at least one Microsoft account"));
        }
        for (String folders : new String[] {"", "    folders: []\n"}) {
            String yaml = minimal("");
            String account = yaml.substring(0, yaml.indexOf("    folders:")) + folders;
            assertThatThrownBy(() -> load(account))
                    .isInstanceOfSatisfying(ConfigException.class, e -> assertThat(e.problems()).containsExactly(
                            "accounts[0].folders must list at least one folder to copy"));
        }
    }

    @Test
    void reportsTheLocationOfEachNullEntry() {
        assertThatThrownBy(() -> load("""
                destinations:
                  fastmail: null
                accounts:
                  - null
                  - name: hotmail
                    email: me@hotmail.test
                    clientId: app
                    folders: [null]
                """))
                .isInstanceOfSatisfying(ConfigException.class, e -> assertThat(e.problems()).containsExactlyInAnyOrder(
                        "destinations.fastmail is empty", "accounts[0] is empty", "accounts[1].folders[0] is empty"));
    }

    @Test
    void rejectsDuplicateAccountNamesIgnoringCase() {
        assertThatThrownBy(() -> load(minimal("") + """
                  - name: Hotmail
                    email: another@hotmail.test
                    folders:
                      - source: inbox
                        destination: fastmail
                        folder: Archive
                """))
                .isInstanceOfSatisfying(ConfigException.class, e -> assertThat(e.problems()).containsExactly(
                        "accounts[1].name Hotmail is used twice"));
    }

    @Test
    void accountTenantOverridesTheSharedTenant() throws IOException {
        Config config = load(minimal("").replace("clientId: app", "clientId: app\n  tenant: organizations")
                .replace("name: hotmail", "name: hotmail\n    tenant: account-tenant"));
        assertThat(config.microsoft().tenant()).isEqualTo("organizations");
        assertThat(config.accounts().getFirst().tenant()).isEqualTo("account-tenant");
    }

    @Test
    void reportsEveryProblemAtOnce() {
        assertThatThrownBy(() -> load("""
                pollInterval: PT30S
                destinations:
                  fastmail:
                    host: imap.fastmail.com
                    port: 99999
                    passwordFile: missing-file
                accounts:
                  - name: "bad name"
                    email: not-an-email
                    folders:
                      - source: junkemail
                        destination: nowhere
                  - name: second
                    email: second@hotmail.test
                    folders:
                      - source: inbox
                        destination: fastmail
                        folder: In
                      - source: INBOX
                        destination: fastmail
                        folder: In again
                """))
                .isInstanceOfSatisfying(ConfigException.class, e -> assertThat(e.problems()).containsExactlyInAnyOrder(
                        "pollInterval must be between PT1M and PT720H, got PT30S",
                        "destinations.fastmail.port must be between 1 and 65535, got 99999",
                        "destinations.fastmail.username is required",
                        "destinations.fastmail.passwordFile " + directory.resolve("missing-file") + " is not a readable file",
                        "accounts[0].name must use only letters, digits, '.', '_' and '-', got bad name",
                        "accounts[0].email must be the Microsoft account's email address",
                        "accounts[0] has no clientId: set microsoft.clientId or the account's clientId",
                        "accounts[0].folders[0].folder is required",
                        "accounts[0].folders[0].destination must name an entry under destinations, got nowhere",
                        "accounts[1] has no clientId: set microsoft.clientId or the account's clientId",
                        "accounts[1].folders[1].source INBOX is listed twice for this account"));
    }

    @Test
    void theEnvironmentCanSetTheDefaultStateDirectory() throws IOException {
        Path file = directory.resolve("config.yaml");
        Files.writeString(file, minimal(""));

        Config config = ConfigLoader.load(file, java.util.Map.of(ConfigLoader.STATE_DIRECTORY_VARIABLE, "/data"));

        assertThat(config.stateDirectory()).isEqualTo(Path.of("/data"));
        assertThat(config.database().url()).isEqualTo("jdbc:sqlite:/data/outlook-to-imap.db");
    }

    @Test
    void theHealthBindAddressIsAHostNameOrAnIpAddress() throws IOException {
        for (String host : new String[] {"localhost", "::", "[::1]", "192.168.1.10", "outlook-to-imap.internal"}) {
            assertThat(load(minimal("monitoring:\n  healthBindAddress: \"" + host + "\"\n")).monitoring().healthBindAddress())
                    .isEqualTo(host);
        }
        for (String bad : new String[] {"", " ", "0.0.0.0:8080", "http://0.0.0.0", "two words"}) {
            assertThatThrownBy(() -> load(minimal("monitoring:\n  healthBindAddress: \"" + bad + "\"\n")))
                    .isInstanceOf(ConfigException.class)
                    .hasMessageContaining("monitoring.healthBindAddress must be a host name or IP address, got \"" + bad + "\"");
        }
    }

    @Test
    void rejectsAnIntervalAboveThirtyDays() {
        assertThatThrownBy(() -> load(minimal("pollInterval: P31D\n")))
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("pollInterval must be between");
    }

    @Test
    void rejectsHeartbeatUrlsWithoutAnHttpHost() {
        for (String url : new String[] {"https:/hc-ping.test/uuid", "https:///uuid", "https:uuid",
                "ftp://example.test/ping", "https://", "https://bad host/ping"}) {
            assertThatThrownBy(() -> load(minimal("monitoring:\n  heartbeatUrl: \"" + url + "\"\n")))
                    .as(url)
                    .isInstanceOf(ConfigException.class)
                    .hasMessageContaining("monitoring.heartbeatUrl must be an http or https URL");
        }
    }

    @Test
    void acceptsHttpHeartbeatUrlsWithCaseInsensitiveSchemes() throws IOException {
        for (String url : new String[] {"https://hc-ping.test/uuid", "HTTPS://hc-ping.test/uuid",
                "HtTp://localhost:8081/ping", "https://[::1]/ping"}) {
            assertThat(load(minimal("monitoring:\n  heartbeatUrl: \"" + url + "\"\n"))
                    .monitoring().heartbeatUrl()).isEqualTo(url);
        }
    }

    @Test
    void rejectsEmptySegmentsInSourceAndDestinationFolderPaths() {
        for (String path : new String[] {"/", "///", "/Inbox", "Projects/", "Projects//2026",
                "Outlook//Junk", "Projects/ /2026", " /Inbox"}) {
            for (String field : new String[] {"source", "folder"}) {
                String original = field.equals("source") ? "source: junkemail" : "folder: Junk";
                String yaml = minimal("").replace(original, field + ": \"" + path + "\"");
                assertThatThrownBy(() -> load(yaml))
                        .as(field + ": " + path)
                        .isInstanceOf(ConfigException.class)
                        .hasMessageContaining("accounts[0].folders[0]." + field)
                        .hasMessageContaining("non-blank path segments");
            }
        }
    }

    @Test
    void acceptsNestedFolderPathsAndSpacesWithinNames() throws IOException {
        Config config = load(minimal("").replace("source: junkemail", "source: Projects/2026 Reports")
                .replace("folder: Junk", "folder: Outlook/Project Reports"));
        Config.FolderMapping mapping = config.accounts().getFirst().folders().getFirst();
        assertThat(mapping.source()).isEqualTo("Projects/2026 Reports");
        assertThat(mapping.destinationFolder()).isEqualTo("Outlook/Project Reports");
    }

    @Test
    void rejectsUnknownSettingsSoTyposDoNotPassSilently() {
        assertThatThrownBy(() -> load(minimal("removeSourceAfterSinc: true\n")))
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("removeSourceAfterSinc");
    }

    @Test
    void rejectsAnotherDatabaseEngine() {
        assertThatThrownBy(() -> load(minimal("database:\n  url: jdbc:mysql://db/x\n")))
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("jdbc:sqlite: or jdbc:postgresql:");
    }

    @Test
    void reportsAMissingFile() {
        assertThatThrownBy(() -> ConfigLoader.load(directory.resolve("nope.yaml")))
                .isInstanceOf(ConfigException.class)
                .hasMessageContaining("cannot read");
    }

    @Test
    void aPasswordFileOthersCanReadGetsAWarningWithTheCommandThatFixesIt() throws IOException {
        assumeTrue(PrivateFiles.supported());
        Path shared = directory.resolve("fastmail-password");
        Files.setPosixFilePermissions(shared, PosixFilePermissions.fromString("rw-r--r--"));
        // A space and a quote, which the command must keep inside one shell word.
        Path groupReadable = directory.resolve("it's secret");
        Files.writeString(groupReadable, "secret\n");
        Files.setPosixFilePermissions(groupReadable, PosixFilePermissions.fromString("rw-r-----"));

        List<String> warnings = warningsWhileLoading(minimal("database:\n  passwordFile: \"it's secret\"\n"));

        assertThat(warnings).containsExactlyInAnyOrder(
                "destinations.fastmail.passwordFile " + shared + " is readable by other users; run: chmod 600 '" + shared + "'",
                "database.passwordFile " + groupReadable + " is readable by other users; run: chmod 600 '"
                        + directory + "/it'\\''s secret'");
    }

    @Test
    void aPasswordFileOnlyItsOwnerCanReadGetsNoWarning() throws IOException {
        assumeTrue(PrivateFiles.supported());
        Files.setPosixFilePermissions(directory.resolve("fastmail-password"), PosixFilePermissions.fromString("rw-------"));

        assertThat(warningsWhileLoading(minimal(""))).isEmpty();
    }

    private List<String> warningsWhileLoading(String yaml) throws IOException {
        Logger logger = (Logger) LoggerFactory.getLogger(ConfigLoader.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            load(yaml);
        } finally {
            logger.detachAppender(appender);
        }
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private String minimal(String extra) {
        return extra + """
                microsoft:
                  clientId: app
                destinations:
                  fastmail:
                    host: imap.fastmail.com
                    username: me
                    passwordFile: fastmail-password
                accounts:
                  - name: hotmail
                    email: me@hotmail.test
                    folders:
                      - source: junkemail
                        destination: fastmail
                        folder: Junk
                """;
    }

    private Config load(String yaml) throws IOException {
        Path file = directory.resolve("config.yaml");
        Files.writeString(file, yaml);
        return ConfigLoader.load(file, java.util.Map.of());
    }
}
