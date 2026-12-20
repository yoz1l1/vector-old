package dev.vector;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class VectorLawDatabaseTest {
    @TempDir
    Path tempDir;

    @AfterEach
    void resetDatabase() {
        VectorLawDatabase.resetForTests();
    }

    @Test
    void createsEditableCopyAndFindsConstitutionArticle() throws Exception {
        String bundled = sampleDatabase();
        VectorLawDatabase.initialize(tempDir,
                new ByteArrayInputStream(bundled.getBytes(StandardCharsets.UTF_8)));

        Path editableFile = tempDir.resolve("vector").resolve("rpm-laws.txt");
        assertTrue(Files.isRegularFile(editableFile));
        assertEquals(bundled, Files.readString(editableFile, StandardCharsets.UTF_8));

        String context = VectorLawDatabase.buildRelevantContext(
                "В какой срок можно подать апелляцию?", 1800);
        assertTrue(context.contains("Конституция штата RPM"));
        assertTrue(context.contains("Статья 11"));
        assertTrue(context.contains("трёх дней"));
    }

    @Test
    void recognizesColloquialMurderQuestionAndFindsCriminalCodeArticle() throws Exception {
        try (var bundled = VectorLawDatabase.class.getResourceAsStream("/vector/laws/rpm-laws.txt")) {
            assertNotNull(bundled);
            VectorLawDatabase.initialize(tempDir, bundled);
        }

        String context = VectorLawDatabase.buildRelevantContext(
                "Если я убью человека, что мне за это будет?", 4000);
        assertTrue(context.contains("Уголовный кодекс штата RPM"));
        assertTrue(context.contains("5.1"));
        assertTrue(context.contains("2 года лишения свободы"));

        String multiple = VectorLawDatabase.buildRelevantContext(
                "Если я убью двоих людей, что мне за это будет?", 4000);
        assertTrue(multiple.contains("5.2"));
        assertTrue(multiple.contains("3 года лишения свободы"));
    }

    @Test
    void searchesAdministrativeCodeAsWellAsCriminalCode() throws Exception {
        try (var bundled = VectorLawDatabase.class.getResourceAsStream("/vector/laws/rpm-laws.txt")) {
            assertNotNull(bundled);
            VectorLawDatabase.initialize(tempDir, bundled);
        }

        String context = VectorLawDatabase.buildRelevantContext(
                "Какое наказание за переход дороги в неположенном месте?", 2500);
        assertTrue(context.contains("Административный кодекс штата RPM"));
        assertTrue(context.contains("2.4"));
        assertTrue(context.contains("500$"));
    }

    @Test
    void neverOverwritesAnExistingUserDatabase() throws Exception {
        Path folder = tempDir.resolve("vector");
        Files.createDirectories(folder);
        Path editableFile = folder.resolve("rpm-laws.txt");
        String userVersion = "Конституция штата RPM\nРаздел II. Права\nСтатья 9. Пользовательская версия: судебная защита.";
        Files.writeString(editableFile, userVersion, StandardCharsets.UTF_8);

        VectorLawDatabase.initialize(tempDir,
                new ByteArrayInputStream(sampleDatabase().getBytes(StandardCharsets.UTF_8)));

        assertEquals(userVersion, Files.readString(editableFile, StandardCharsets.UTF_8));
        String context = VectorLawDatabase.buildRelevantContext("право на судебную защиту", 1200);
        assertTrue(context.contains("Пользовательская версия"));
    }

    @Test
    void detectsUserEditsWithoutRestarting() throws Exception {
        VectorLawDatabase.initialize(tempDir,
                new ByteArrayInputStream(sampleDatabase().getBytes(StandardCharsets.UTF_8)));
        Path editableFile = tempDir.resolve("vector").resolve("rpm-laws.txt");

        String replacement = "Конституция штата RPM\nРаздел II. Права граждан\n"
                + "Статья 8. Каждый гражданин вправе подать петицию в Правительство.";
        Files.writeString(editableFile, replacement, StandardCharsets.UTF_8);

        String context = VectorLawDatabase.buildRelevantContext("Как подать петицию?", 1200);
        assertTrue(context.contains("Статья 8"));
        assertTrue(context.contains("петицию"));
    }

    @Test
    void ignoresUnrelatedConversationAndDoesNotInventMissingProvisions() throws Exception {
        VectorLawDatabase.initialize(tempDir,
                new ByteArrayInputStream(sampleDatabase().getBytes(StandardCharsets.UTF_8)));

        assertEquals("", VectorLawDatabase.buildRelevantContext("Как дела сегодня?", 1200));

        String noMatch = VectorLawDatabase.buildRelevantContext(
                "Какая ответственность за незаконную рыбалку?", 1200);
        assertTrue(noMatch.contains("подходящие положения не найдены"));
    }

    private static String sampleDatabase() {
        return """
                Конституция штата RPM
                Раздел II. Права и свободы граждан
                Статья 11. Каждый гражданин вправе подать апелляцию на решение суда в течение трёх дней.
                Статья 23. Подпись Губернатора обязательна для постановления.
                Раздел 1. Общественный порядок
                1.2 Драка в общественном месте.
                Штраф: 2.000$
                Уголовный кодекс штата.
                Раздел 1. Преступления
                Глава 1. Преступление
                5.1 Убийство — умышленное причинение смерти другому лицу.
                2 года лишения свободы.
                """;
    }
}
