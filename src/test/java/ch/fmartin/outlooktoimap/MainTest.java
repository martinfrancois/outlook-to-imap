package ch.fmartin.outlooktoimap;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fmartin.outlooktoimap.config.ConfigLoader;
import ch.fmartin.outlooktoimap.store.Store;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class MainTest {

    @TempDir
    Path directory;

    private Path config;
    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();

    @BeforeEach
    void writeConfig() throws Exception {
        Files.writeString(directory.resolve("password"), "secret");
        config = directory.resolve("config.yaml");
        Files.writeString(config, """
                microsoft:
                  clientId: 11111111-2222-3333-4444-555555555555
                monitoring:
                  healthPort: 0
                destinations:
                  fastmail:
                    host: 127.0.0.1
                    port: 1
                    username: me
                    passwordFile: password
                accounts:
                  - name: hotmail
                    email: me@hotmail.test
                    folders:
                      - source: junkemail
                        destination: fastmail
                        folder: Outlook Junk
                """);
    }

    @Test
    void onceWithoutASavedLoginFailsTheAccountAndSaysHowToFixIt() {
        int exit = run("--config", config.toString(), "once");

        assertThat(exit).isEqualTo(Main.EXIT_ACCOUNT_FAILED);
        assertThat(out.toString()).contains("hotmail: 0 imported").contains("outlook-to-imap authorize hotmail");
    }

    @Test
    void statusShowsTheLastPoll() {
        run("--config", config.toString(), "once");

        assertThat(run("--config", config.toString(), "status")).isZero();
        assertThat(out.toString()).contains("hotmail: last success never").contains("1 failed").contains("error: account hotmail needs a new login");
    }

    @Test
    void anInvalidConfigurationExitsWithItsOwnCode() throws Exception {
        Files.writeString(config, "pollInterval: PT1S\n");

        assertThat(run("--config", config.toString(), "once")).isEqualTo(Main.EXIT_CONFIG);
        assertThat(err.toString()).contains("pollInterval must be between").contains("accounts must list");
    }

    @Test
    void aHealthBindAddressThatDoesNotResolveIsAConfigurationError() throws Exception {
        Files.writeString(config, Files.readString(config)
                .replace("healthPort: 0", "healthPort: 8080\n  healthBindAddress: outlook-to-imap.invalid"));

        assertThat(run("--config", config.toString(), "run")).isEqualTo(Main.EXIT_CONFIG);
        assertThat(err.toString()).contains("monitoring.healthBindAddress \"outlook-to-imap.invalid\" does not resolve");
    }

    @Test
    void authorizeNeedsAConfiguredAccount() {
        assertThat(run("--config", config.toString(), "authorize", "nobody")).isEqualTo(2);
        assertThat(err.toString()).contains("no account named nobody").contains("[hotmail]");
    }

    @Test
    void configOptionAlsoWorksAfterTheSubcommand() {
        assertThat(run("once", "--config", config.toString())).isEqualTo(Main.EXIT_ACCOUNT_FAILED);
        assertThat(run("status", "--config", config.toString())).isZero();
        assertThat(out.toString()).contains("hotmail: last success never");
    }

    @Test
    void helpListsTheCommands() {
        assertThat(run("--help")).isZero();
        assertThat(out.toString()).contains("authorize").contains("run").contains("once").contains("status");
    }

    @Test
    void onceReturnsBusyWhenAnotherPollHoldsTheLease() {
        try (Store store = Store.open(ConfigLoader.load(config).database())) {
            Instant now = Instant.now();
            assertThat(store.acquireLease("other", now, now.plusSeconds(900))).isTrue();
            assertThat(run("--config", config.toString(), "once")).isEqualTo(Main.EXIT_BUSY);
            assertThat(run("--config", config.toString(), "once", "--dry-run"))
                    .isEqualTo(Main.EXIT_ACCOUNT_FAILED);
            assertThat(out.toString()).contains("outlook-to-imap authorize hotmail");
        }
    }

    @Test
    void statusShowsAccountsThatHaveNeverBeenPolled() {
        assertThat(run("--config", config.toString(), "status")).isZero();
        assertThat(out.toString()).contains("hotmail: never polled");
    }

    @Test
    void versionIdentifiesTheApplication() {
        assertThat(run("--version")).isZero();
        assertThat(out.toString()).startsWith("outlook-to-imap ");
    }

    private int run(String... args) {
        CommandLine cli = Main.commandLine();
        cli.setOut(new PrintWriter(out, true));
        cli.setErr(new PrintWriter(err, true));
        return cli.execute(args);
    }
}
