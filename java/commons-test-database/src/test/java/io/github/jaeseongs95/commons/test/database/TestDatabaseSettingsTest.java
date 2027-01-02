// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2026 Jaeseong Song

package io.github.jaeseongs95.commons.test.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.veridger.adapter.junit5.VeridgerCase;
import org.veridger.adapter.junit5.VeridgerKind;

/**
 * The connection of the tests of the managed schema has no default: a setting that is not given is an error that names it, so that a run without a database neither guesses one nor
 * skips a test. This class needs no database.
 */
@VeridgerKind("UNIT")
class TestDatabaseSettingsTest {
    @Test
    @VeridgerCase("CF-TC-UNIT-0006")
    void thePropertyComesBeforeTheVariableAndAMissingSettingIsNamed() {
        assertEquals("of the property", TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> "of the property", _ -> "of the environment"));
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> null, _ -> null));
        assertTrue(failure.getMessage().contains("a.property") && failure.getMessage().contains("A_VARIABLE"), failure.getMessage());
    }

    @Test
    void aSettingIsThePropertyAndElseTheEnvironmentVariable() {
        assertEquals("of the property", TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> "of the property", _ -> "of the environment"));
        assertEquals("of the environment", TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> " ", _ -> "of the environment"));
    }

    @Test
    void aSettingThatIsNotGivenIsAnErrorThatNamesItAndTheTask() {
        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> TestDatabaseSettings.setting("a.property", "A_VARIABLE", _ -> null, _ -> ""));
        for (String named : new String[] {"a.property", "A_VARIABLE", "databaseTest"}) {
            assertTrue(failure.getMessage().contains(named), failure.getMessage());
        }
        assertFalse(failure.getMessage().contains("businessDbTest"), failure.getMessage());
    }

    private static Map<String, String> values(Path folder, Path passwordFile) {
        return new HashMap<>(Map.of("p.url", "jdbc:postgresql://h/db", "p.user", "owner", "p.passwordFile", passwordFile.toString(), "p.driverPath", folder.toString()));
    }

    private static String refusal(Map<String, String> values) {
        return assertThrows(IllegalStateException.class, () -> TestDatabaseSettings.from("p", "P", values::get, _ -> null)).getMessage();
    }

    // TODO-CASE 첫 줄이 빈 암호 파일은 설정 단계에서 속성과 경로를 알려 거절하고 내용은 싣지 않음
    @Test
    void aPasswordFileWithNothingOnItsFirstLineIsRefused(@TempDir Path folder) throws IOException {
        for (String content : new String[] {"", "\n", "\r\nnot-a-password"}) {
            Path file = Files.writeString(folder.resolve("empty.pw"), content, StandardCharsets.UTF_8);
            String message = refusal(values(folder, file));
            assertTrue(message.contains("p.passwordFile") && message.contains(file.toString()), message);
            assertFalse(message.contains("not-a-password"), message);
        }
    }

    // TODO-CASE 첫 줄이 CRLF로 끝나는 암호 파일은 받고 설정의 글에는 URL도 파일 경로도 없음
    @Test
    void aPasswordOnTheFirstLineIsTakenAndTheSettingsShowNoUrl(@TempDir Path folder) throws IOException {
        Path file = Files.writeString(folder.resolve("owner.pw"), "secret\r\nsecond line", StandardCharsets.UTF_8);

        TestDatabaseSettings settings = TestDatabaseSettings.from("p", "P", values(folder, file)::get, _ -> null);

        assertEquals(file, settings.passwordFile());
        assertFalse(settings.toString().contains("jdbc:") || settings.toString().contains(file.toString()), settings.toString());
    }

    // TODO-CASE 암호는 제품의 연결 코드처럼 첫 줄을 읽어 주고 설정의 글에는 싣지 않음
    @Test
    void thePasswordsAreReadForATestThatHandsThemOn(@TempDir Path folder) throws IOException {
        Path owner = Files.writeString(folder.resolve("owner.pw"), "\uFEFF owner-word \r\nsecond line", StandardCharsets.UTF_8);
        Path application = Files.writeString(folder.resolve("app.pw"), "app-word\n", StandardCharsets.UTF_8);
        Map<String, String> values = values(folder, owner);

        TestDatabaseSettings alone = TestDatabaseSettings.from("p", "P", values::get, _ -> null);
        assertEquals("owner-word", alone.password());
        assertEquals(Optional.empty(), alone.applicationPassword());

        values.put("p.applicationUser", "app");
        values.put("p.applicationPasswordFile", application.toString());
        TestDatabaseSettings both = TestDatabaseSettings.from("p", "P", values::get, _ -> null);

        assertEquals("owner-word", both.password());
        assertEquals(Optional.of("app-word"), both.applicationPassword());
        assertFalse(both.toString().contains("owner-word") || both.toString().contains("app-word"), both.toString());
    }

    // TODO-CASE 암호 파일이 폴더면 속성을 알려 거절
    @Test
    void aPasswordFileThatIsNoFileIsRefused(@TempDir Path folder) {
        assertTrue(refusal(values(folder, folder)).contains("p.passwordFile"));
        Map<String, String> application = values(folder, folder.resolve("absent"));
        assertTrue(refusal(application).contains("absent"));
    }

    // TODO-CASE H2 메모리 DB는 암호 파일과 드라이버 없이 설정하고 다른 DB는 이름을 알려 요구
    @Test
    void aMemoryDatabaseNeedsNoPasswordFileAndNoDriver() {
        Map<String, String> memory = Map.of("p.url", "jdbc:h2:mem:app", "p.user", "sa");

        TestDatabaseSettings settings = TestDatabaseSettings.from("p", "P", memory::get, _ -> null);

        assertNull(settings.passwordFile());
        assertNull(settings.driverPath());
        assertEquals("", settings.password());
        assertEquals(Optional.empty(), settings.applicationPassword());
        assertTrue(refusal(Map.of("p.url", "jdbc:postgresql://h/db", "p.user", "owner")).contains("p.passwordFile"));
    }

    // TODO-CASE 지원하는 DB의 JDBC URL이 아니면 설정 단계에서 속성을 알려 거절하고 URL은 싣지 않음
    @Test
    void aUrlOfNoSupportedDatabaseIsRefused(@TempDir Path folder) throws IOException {
        Path file = Files.writeString(folder.resolve("owner.pw"), "secret", StandardCharsets.UTF_8);
        for (String url : new String[] {"h:5432/db?password=hidden", "jdbc:nothing://h/db?password=hidden"}) {
            Map<String, String> values = values(folder, file);
            values.put("p.url", url);

            String message = refusal(values);

            assertTrue(message.contains("p.url") && message.contains("P_URL"), message);
            assertFalse(message.contains("hidden"), message);
        }
    }

    // TODO-CASE 메시지의 DB 이름은 URL의 선택 사항을 싣지 않음
    @Test
    void theNameOfADatabaseLeavesTheOptionsOut() {
        assertEquals("db", TestDatabaseSettings.databaseName("jdbc:postgresql://h/db?x=1"));
        assertEquals("app", TestDatabaseSettings.databaseName("jdbc:h2:mem:app;DB_CLOSE_DELAY=-1"));
        assertEquals("commons_test", TestDatabaseSettings.databaseName("jdbc:sqlserver://h:1;databaseName=commons_test;user=x"));
    }
}
