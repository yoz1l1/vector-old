package dev.vector;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Local searchable knowledge base for the RPM role-play laws.
 *
 * The bundled resource is copied to config/vector/rpm-laws.txt on first launch.
 * The external file is authoritative afterwards and is re-hashed for every
 * request, so replacing/editing it while Minecraft is running takes effect
 * without restarting the game or reinstalling the mod.
 */
public final class VectorLawDatabase {
    private static final String RESOURCE_PATH = "/vector/laws/rpm-laws.txt";
    private static final String CONTEXT_MARKER = "ВЫДЕРЖКИ ИЗ БАЗЫ ЗАКОНОВ RPM";
    private static final int MAX_DATABASE_BYTES = 2 * 1024 * 1024;
    private static final Pattern CONSTITUTION_ARTICLE =
            Pattern.compile("^Статья\\s+(\\d+)\\.\\s*(.*)$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern NUMBERED_ARTICLE =
            Pattern.compile("^(\\d+(?:\\.\\d+)+)\\s+(.+)$");
    private static final Pattern SECTION_HEADING =
            Pattern.compile("^(Раздел|Глава)\\s+(.+)$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern PLAYER_REQUEST =
            Pattern.compile("(?im)^\\s*ЗАПРОС ИГРОКА:\\s*(.+?)\\s*$");
    private static final Pattern ARTICLE_REFERENCE =
            Pattern.compile("(?iu)(?:статья|пункт|по)\\s*(\\d{1,2}(?:\\.\\d{1,2}){0,2})");
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{N}]+");

    private static final Set<String> STOP_WORDS = Set.of(
            "что", "как", "кто", "где", "когда", "почему", "зачем", "можно", "нужно",
            "ли", "мне", "меня", "мной", "ему", "она", "они", "это", "этот",
            "эта", "эти", "там", "тут", "есть", "был", "была", "были", "будет",
            "если", "или", "при", "для", "про", "под", "над", "без", "после",
            "перед", "между", "так", "же", "уже", "ещё", "еще", "сам", "свой",
            "своём", "своем", "штат", "rpm", "кодекс", "закону", "закона", "закон",
            "статья", "пункт", "согласно", "правил", "правила"
    );

    private static final String[] STEM_SUFFIXES = {
            "иями", "ями", "ами", "иями", "иями", "иями", "иями",
            "ого", "его", "ому", "ему", "ыми", "ими", "ать", "ять", "ить", "еть",
            "ться", "тся", "ами", "ями", "ией", "иям", "иях", "иях", "ов", "ев",
            "ей", "ам", "ям", "ах", "ях", "ом", "ем", "ой", "ый", "ий",
            "ая", "яя", "ое", "ее", "ые", "ие", "ую", "юю", "а", "я",
            "ы", "и", "у", "ю", "е", "ь"
    };

    private static final String[] LEGAL_TRIGGERS = {
            "закон", "кодекс", "конституц", "стать", "апелляц", "суд", "адвокат",
            "задерж", "арест", "штраф", "наказан", "лишени", "преступ", "правонаруш",
            "ответствен", "обвин", "доказат", "полномоч", "должност", "взятк",
            "оруж", "наркот", "краж", "граб", "разб", "оскорб", "митинг", "петици",
            "неприкоснов", "наруш", "похищ", "собствен", "самообор", "военн",
            "дискрим", "клевет", "драк", "парков", "пешеход", "встречн",
            "выбор", "служебн", "обязанност", "разрешен", "запрещен", "свидетел",
            "вред", "ущерб", "вымог", "террор", "казино",
            "убий", "убью", "убил", "убить", "убива", "смерт", "деян",
            "лишить жизни", "лишение жизни", "погиб", "труп"
    };

    private static volatile Path databaseFile;
    private static volatile String cachedDigest = "";
    private static volatile List<LawArticle> cachedArticles = List.of();

    private VectorLawDatabase() {}

    /** Creates the editable per-user database and loads its initial index. */
    public static synchronized void initialize(Path configDirectory) {
        try (InputStream bundled = VectorLawDatabase.class.getResourceAsStream(RESOURCE_PATH)) {
            initialize(configDirectory, bundled);
        } catch (Exception exception) {
            System.err.println("[VECTOR] Не удалось инициализировать базу законов RPM: "
                    + safeMessage(exception));
        }
    }

    /** Package-private overload keeps initialization deterministic in unit tests. */
    static synchronized void initialize(Path configDirectory, InputStream bundledDocument) throws IOException {
        if (configDirectory == null) throw new IOException("Не задана папка конфигурации Minecraft.");
        Path folder = configDirectory.resolve("vector");
        Files.createDirectories(folder);
        databaseFile = folder.resolve("rpm-laws.txt");

        if (!Files.exists(databaseFile)) {
            if (bundledDocument == null) {
                throw new IOException("Встроенный файл законов не найден: " + RESOURCE_PATH);
            }
            try (InputStream input = bundledDocument) {
                Files.copy(input, databaseFile);
            }
        } else if (bundledDocument != null) {
            bundledDocument.close();
        }

        refreshIndex();
        System.out.println("[VECTOR] База законов RPM загружена: " + cachedArticles.size()
                + " статей. Файл: " + databaseFile);
    }

    /** Returns the editable user copy, or null before initialization. */
    public static Path getDatabasePath() {
        return databaseFile;
    }

    /**
     * Extracts the actual spoken question from GameAgent's structured prompt.
     * Other callers may pass a plain question, which is returned unchanged.
     */
    static String extractQuestion(String prompt) {
        if (prompt == null) return "";
        Matcher matcher = PLAYER_REQUEST.matcher(prompt);
        return matcher.find() ? matcher.group(1).trim() : prompt.trim();
    }

    /** True when a prompt already contains legal material from this database. */
    static boolean hasLawContext(String prompt) {
        return prompt != null && prompt.contains(CONTEXT_MARKER);
    }

    /**
     * Adds only the passages most relevant to a legal/RP-law question.
     * The document is refreshed from disk whenever its contents change.
     */
    public static String buildRelevantContext(String prompt, int maxChars) {
        String query = extractQuestion(prompt);
        if (!isLegalQuestion(query)) return "";

        int outputLimit = Math.max(512, Math.min(6500, maxChars));
        final List<LawArticle> articles;
        try {
            articles = refreshIndex();
        } catch (IOException exception) {
            return CONTEXT_MARKER + "\nЛокальный файл базы законов недоступен: "
                    + safeMessage(exception)
                    + ". Не делай выводов о разрешённости или запрете; попроси проверить файл config/vector/rpm-laws.txt.";
        }

        List<String> queryWords = expandedSearchWords(query);
        if (queryWords.isEmpty()) {
            return CONTEXT_MARKER + "\nВопрос похож на правовой, но в нём не удалось выделить предмет поиска. "
                    + "Попроси пользователя уточнить ситуацию или номер статьи.";
        }

        List<ScoredArticle> ranked = new ArrayList<>();
        Matcher reference = ARTICLE_REFERENCE.matcher(query);
        String requestedArticle = reference.find() ? reference.group(1) : "";
        for (LawArticle article : articles) {
            int score = score(article, queryWords);
            if (!requestedArticle.isBlank() && requestedArticle.equals(article.number)) score += 30;
            if (score > 0) ranked.add(new ScoredArticle(article, score));
        }
        ranked.sort(Comparator.comparingInt((ScoredArticle item) -> item.score).reversed());

        StringBuilder context = new StringBuilder(CONTEXT_MARKER)
                .append("\nЭто внутренняя база законов RP-штата RPM, а не законодательство реальных стран.")
                .append("\nИспользуй приведённые ниже статьи как первичный источник и указывай документ и номер пункта.");

        if (ranked.isEmpty()) {
            context.append("\nПо локальному поиску подходящие положения не найдены. "
                    + "Не выдумывай статью и не заключай, что действие разрешено или запрещено; "
                    + "сообщи, что в текущей базе нет найденного подтверждения.");
            return context.length() > outputLimit ? context.substring(0, outputLimit) : context.toString();
        }

        context.append("\n\nНАЙДЕННЫЕ ПОЛОЖЕНИЯ:\n");
        int included = 0;
        for (ScoredArticle result : ranked) {
            if (included >= 6) break;
            String block = "\n[" + result.article.sourceLabel + "]\n" + result.article.text + "\n";
            int remaining = outputLimit - context.length();
            if (remaining <= 100) break;
            if (block.length() > remaining) {
                context.append(block, 0, remaining);
                break;
            }
            context.append(block);
            included++;
        }
        return context.toString();
    }

    /** Instructions shared by cloud and local models whenever law context is available. */
    static String systemRules() {
        return "\n\nПРАВИЛА ИСПОЛЬЗОВАНИЯ БАЗЫ ЗАКОНОВ RPM: если в запросе переданы выдержки из базы, "
                + "сначала опирайся на них, а не на общие знания или реальное законодательство. "
                + "Указывай точное название кодекса/Конституции и номер статьи или пункта. "
                + "Не придумывай статьи, санкции, сроки, полномочия и исключения. "
                + "Отделяй прямое содержание нормы от своего толкования. "
                + "Если выдержек недостаточно или поиск ничего не нашёл, прямо скажи, что текущая база не позволяет подтвердить ответ; "
                + "не делай вывод, что действие автоматически разрешено или запрещено. "
                + "При противоречии между выдержками укажи на него и не выбирай норму молча. "
                + "Эти нормы относятся только к RP-штату RPM, а не к реальным законам.";
    }

    private static boolean isLegalQuestion(String query) {
        String value = normalize(query);
        if (value.isBlank()) return false;
        for (String trigger : LEGAL_TRIGGERS) {
            if (value.contains(trigger)) return true;
        }
        return value.contains("могу ли") || value.contains("имею ли право")
                || value.contains("имеет ли право") || value.contains("законно ли")
                || value.contains("разрешено ли") || value.contains("что будет если")
                || value.contains("что мне будет") || value.contains("что мне грозит")
                || value.contains("что будет за") || value.contains("какое наказание")
                || value.contains("какая ответственность") || value.contains("накажут ли");
    }

    /**
     * Maps everyday descriptions to the wording used in the legal documents.
     * For example, "если я убью человека" should retrieve the murder provisions
     * even though the database says "Убийство — умышленное причинение смерти".
     */
    private static List<String> expandedSearchWords(String query) {
        List<String> words = new ArrayList<>(significantWords(query));
        String value = normalize(query);
        if (containsAny(value, "убью", "убил", "убить", "убий", "лишить жизни",
                "лишил жизни", "лишение жизни")) {
            addSearchWords(words, "убийство умышленное причинение смерти");
            if (containsAny(value, "двоих", "двух", "нескольких", "несколько",
                    "двух людей", "нескольких людей")) {
                addSearchWords(words, "двух лиц");
            }
        }
        if (containsAny(value, "случайно", "по неосторожности", "нечаянно")) {
            addSearchWords(words, "причинение смерти по неосторожности");
        }
        if (containsAny(value, "ограб", "ограбил", "ограбить")) {
            addSearchWords(words, "грабёж хищение чужого имущества");
        }
        if (containsAny(value, "украл", "украсть", "краж")) {
            addSearchWords(words, "хищение имущества");
        }
        return words;
    }

    private static void addSearchWords(List<String> target, String phrase) {
        for (String word : significantWords(phrase)) {
            if (!target.contains(word)) target.add(word);
        }
    }

    private static boolean containsAny(String value, String... fragments) {
        for (String fragment : fragments) {
            if (value.contains(fragment)) return true;
        }
        return false;
    }

    private static synchronized List<LawArticle> refreshIndex() throws IOException {
        Path file = databaseFile;
        if (file == null) throw new IOException("База законов ещё не инициализирована.");
        if (!Files.isRegularFile(file)) throw new IOException("Файл " + file + " не найден.");
        long size = Files.size(file);
        if (size <= 0 || size > MAX_DATABASE_BYTES) {
            throw new IOException("Размер файла базы законов должен быть от 1 байта до 2 МиБ.");
        }
        byte[] bytes = Files.readAllBytes(file);
        String digest = sha256(bytes);
        if (!digest.equals(cachedDigest)) {
            String source = new String(bytes, StandardCharsets.UTF_8);
            List<LawArticle> parsed = parseArticles(source);
            if (parsed.isEmpty()) {
                throw new IOException("В файле не найдены статьи. Предыдущий индекс оставлен без изменений.");
            }
            cachedArticles = List.copyOf(parsed);
            cachedDigest = digest;
        }
        return cachedArticles;
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte value : digest) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 недоступен в Java runtime.", impossible);
        }
    }

    private static List<LawArticle> parseArticles(String source) {
        List<LawArticle> result = new ArrayList<>();
        List<String> hierarchy = new ArrayList<>();
        String document = "Конституция штата RPM";
        boolean constitutionArticle23Seen = false;
        ArticleBuilder current = null;

        for (String rawLine : source.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;

            if (line.toLowerCase(Locale.ROOT).startsWith("уголовный кодекс штата")) {
                flush(result, current);
                current = null;
                document = "Уголовный кодекс штата RPM";
                hierarchy.clear();
                constitutionArticle23Seen = false;
                continue;
            }

            Matcher sectionMatcher = SECTION_HEADING.matcher(line);
            if (sectionMatcher.matches()) {
                flush(result, current);
                current = null;
                if (document.equals("Конституция штата RPM") && constitutionArticle23Seen
                        && line.matches("(?iu)^Раздел\\s+1\\..*")) {
                    document = "Административный кодекс штата RPM";
                    hierarchy.clear();
                }
                String kind = sectionMatcher.group(1);
                if (kind.equalsIgnoreCase("Раздел")) {
                    hierarchy.clear();
                } else {
                    hierarchy.removeIf(value -> value.regionMatches(true, 0, "Глава", 0, 5));
                }
                hierarchy.add(line);
                continue;
            }

            Matcher constitutionalMatcher = CONSTITUTION_ARTICLE.matcher(line);
            if (constitutionalMatcher.matches()) {
                flush(result, current);
                String number = constitutionalMatcher.group(1);
                current = new ArticleBuilder(document, hierarchy, number, line);
                if ("23".equals(number)) constitutionArticle23Seen = true;
                continue;
            }

            Matcher numberedMatcher = NUMBERED_ARTICLE.matcher(line);
            if (numberedMatcher.matches() && !document.equals("Конституция штата RPM")) {
                flush(result, current);
                current = new ArticleBuilder(document, hierarchy,
                        numberedMatcher.group(1), line);
                continue;
            }

            if (current != null) current.content.append('\n').append(line);
        }

        flush(result, current);
        return result;
    }

    private static void flush(List<LawArticle> output, ArticleBuilder builder) {
        if (builder == null) return;
        String text = builder.content.toString().trim();
        if (text.isBlank()) return;
        StringBuilder label = new StringBuilder(builder.document);
        for (String heading : builder.hierarchy) label.append(" — ").append(heading);
        label.append(" — ").append(builder.number);
        output.add(new LawArticle(builder.document, builder.number, label.toString(), text));
    }

    private static int score(LawArticle article, List<String> queryWords) {
        int score = 0;
        for (String queryWord : queryWords) {
            if (article.words.contains(queryWord)) {
                score += 6;
            } else if (article.stems.contains(stem(queryWord))) {
                score += 3;
            }
        }
        return score;
    }

    private static List<String> significantWords(String text) {
        List<String> result = new ArrayList<>();
        Matcher matcher = WORDS.matcher(normalize(text));
        while (matcher.find()) {
            String word = matcher.group();
            if (word.length() < 3 || STOP_WORDS.contains(word)) continue;
            if (!result.contains(word)) result.add(word);
        }
        return result;
    }

    private static String stem(String word) {
        String value = word;
        for (String suffix : STEM_SUFFIXES) {
            if (value.length() - suffix.length() >= 4 && value.endsWith(suffix)) {
                value = value.substring(0, value.length() - suffix.length());
                break;
            }
        }
        return value.length() > 6 ? value.substring(0, 6) : value;
    }

    private static String normalize(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replaceAll("[^\\p{L}\\p{N}. ]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String safeMessage(Exception exception) {
        return exception.getMessage() == null || exception.getMessage().isBlank()
                ? exception.getClass().getSimpleName() : exception.getMessage();
    }

    static synchronized void resetForTests() {
        databaseFile = null;
        cachedDigest = "";
        cachedArticles = List.of();
    }

    private static final class ArticleBuilder {
        final String document;
        final List<String> hierarchy;
        final String number;
        final StringBuilder content = new StringBuilder();

        ArticleBuilder(String document, List<String> hierarchy, String number, String header) {
            this.document = document;
            this.hierarchy = List.copyOf(hierarchy);
            this.number = number;
            this.content.append(header);
        }
    }

    private static final class LawArticle {
        final String document;
        final String number;
        final String sourceLabel;
        final String text;
        final Set<String> words;
        final Set<String> stems;

        LawArticle(String document, String number, String sourceLabel, String text) {
            this.document = document;
            this.number = number;
            this.sourceLabel = sourceLabel;
            this.text = text;
            this.words = new HashSet<>(significantWords(text));
            this.stems = new HashSet<>();
            for (String word : words) stems.add(stem(word));
        }
    }

    private static final class ScoredArticle {
        final LawArticle article;
        final int score;

        ScoredArticle(LawArticle article, int score) {
            this.article = article;
            this.score = score;
        }
    }
}
