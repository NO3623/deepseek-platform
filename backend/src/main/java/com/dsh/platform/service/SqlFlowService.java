package com.dsh.platform.service;

import com.dsh.platform.runtime.DataPaths;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds a data-lineage graph from the {@code .sql} jobs inside a session
 * workspace. Tables and SQL files are both graph nodes: an input table points to
 * the job that reads it, and the job points to every table it writes.
 *
 * <p>The parser is intentionally lightweight. It strips comments and string
 * literals and looks for the common DDL/DML shapes used by ETL jobs
 * ({@code FROM}, {@code JOIN}, {@code INSERT INTO}, {@code CREATE TABLE AS},
 * {@code MERGE INTO}, {@code UPDATE}). It is not a full SQL grammar and never
 * executes the statements.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SqlFlowService {

    private static final int MAX_FILES = 60;
    private static final int MAX_DEPTH = 4;
    private static final long MAX_FILE_BYTES = 512 * 1024;

    private static final String NAME = "([a-zA-Z_][\\w$]*(?:\\.[a-zA-Z_][\\w$]*){0,2})";

    private static final Pattern INPUT = Pattern.compile(
            "(?i)\\b(?:from|join)\\s+" + NAME);
    private static final Pattern INSERT = Pattern.compile(
            "(?i)\\binsert\\s+(?:overwrite\\s+)?(?:into\\s+)?(?:table\\s+)?" + NAME);
    private static final Pattern CREATE_TABLE = Pattern.compile(
            "(?i)\\bcreate\\s+(?:or\\s+replace\\s+)?(?:temporary\\s+|temp\\s+|external\\s+)?table\\s+"
                    + "(?:if\\s+not\\s+exists\\s+)?" + NAME);
    private static final Pattern MERGE = Pattern.compile(
            "(?i)\\bmerge\\s+into\\s+" + NAME);
    private static final Pattern UPDATE = Pattern.compile(
            "(?i)\\bupdate\\s+" + NAME);
    private static final Pattern DELETE = Pattern.compile(
            "(?i)\\bdelete\\s+from\\s+" + NAME);
    private static final Pattern CTE = Pattern.compile(
            "(?i)(?:\\bwith\\b|,)\\s*([a-zA-Z_][\\w$]*)\\s+as\\s*\\(");
    private static final Pattern JOIN_FEATURE = Pattern.compile("(?i)\\bjoin\\b");
    private static final Pattern WHERE_FEATURE = Pattern.compile("(?i)\\bwhere\\b");
    private static final Pattern GROUP_FEATURE = Pattern.compile("(?i)\\bgroup\\s+by\\b");
    private static final Pattern UNION_FEATURE = Pattern.compile("(?i)\\bunion\\b");

    private static final Set<String> NOT_TABLES = Set.of(
            "select", "values", "lateral", "unnest", "dual", "table",
            "set", "where", "on", "as", "if", "exists", "only", "partition"
    );

    /** Words that introduce a {@code FROM} clause inside a function call, not a table. */
    private static final Set<String> FROM_PREFIX_SKIP = Set.of(
            "year", "quarter", "month", "week", "day", "hour", "minute", "second",
            "epoch", "dow", "doy", "isodow", "isoyear", "timezone", "both", "leading", "trailing"
    );

    private static final Pattern LAST_WORD = Pattern.compile("([A-Za-z_]+)$");

    private final DataPaths dataPaths;

    public Map<String, Object> analyze(UUID userId, UUID sessionId) {
        Path workspace = dataPaths.workspaceDir(userId, sessionId);
        List<Path> sqlFiles = new ArrayList<>();
        try (var stream = Files.walk(workspace, MAX_DEPTH)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".sql"))
                    .sorted(Comparator.comparing(Path::toString))
                    .limit(MAX_FILES)
                    .forEach(sqlFiles::add);
        } catch (IOException e) {
            log.debug("Cannot scan workspace {}: {}", workspace, e.getMessage());
        }

        Map<String, Map<String, Object>> tableNodes = new LinkedHashMap<>();
        List<Map<String, Object>> jobNodes = new ArrayList<>();
        List<Map<String, Object>> edges = new ArrayList<>();
        List<Map<String, Object>> files = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> edgeIds = new HashSet<>();
        int jobNumber = 0;

        for (Path path : sqlFiles) {
            String relPath = workspace.relativize(path).toString().replace('\\', '/');
            String fileName = path.getFileName().toString();
            long size = 0;
            try {
                size = Files.size(path);
            } catch (IOException ignored) {
            }
            if (size > MAX_FILE_BYTES) {
                warnings.add(fileName + " 超过 512 KB，已跳过");
                continue;
            }

            String sql;
            try {
                sql = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            } catch (IOException e) {
                warnings.add(fileName + " 无法读取");
                continue;
            }

            Parsed parsed = parse(sql);
            if (parsed.inputs.isEmpty() && parsed.outputs.isEmpty()) {
                warn(warnings, fileName);
                continue;
            }

            jobNumber++;
            String jobId = "job-" + jobNumber;
            List<String> inputs = new ArrayList<>(parsed.inputs);
            List<String> outputs = new ArrayList<>(parsed.outputs);

            Map<String, Object> jobData = new LinkedHashMap<>();
            jobData.put("kind", "job");
            jobData.put("label", fileName);
            jobData.put("relPath", relPath);
            jobData.put("statements", parsed.statements);
            jobData.put("inputs", inputs);
            jobData.put("outputs", outputs);
            jobData.put("operations", new ArrayList<>(parsed.operations()));
            jobData.put("analysis", buildAnalysis(parsed, inputs, outputs));
            jobNodes.add(node(jobId, jobData));

            for (String table : parsed.inputs) {
                String tableId = tableNode(tableNodes, table);
                addEdge(edges, edgeIds, tableId, jobId);
            }
            for (String table : parsed.outputs) {
                String tableId = tableNode(tableNodes, table);
                addEdge(edges, edgeIds, jobId, tableId);
            }

            Map<String, Object> file = new LinkedHashMap<>();
            file.put("name", fileName);
            file.put("relPath", relPath);
            file.put("size", size);
            file.put("statements", parsed.statements);
            file.put("inputs", inputs);
            file.put("outputs", outputs);
            file.put("operations", new ArrayList<>(parsed.operations()));
            files.add(file);
        }

        List<Map<String, Object>> nodes = new ArrayList<>(tableNodes.values());
        nodes.addAll(jobNodes);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("nodes", nodes);
        result.put("edges", edges);
        result.put("files", files);
        result.put("tables", tableNodes.size());
        result.put("jobs", jobNodes.size());
        result.put("warnings", warnings);
        return result;
    }

    private void warn(List<String> warnings, String fileName) {
        warnings.add(fileName + " 未识别到表依赖");
    }

    private String tableNode(Map<String, Map<String, Object>> tables, String displayName) {
        String key = displayName.toLowerCase(Locale.ROOT);
        String id = "table-" + key.replace('.', '-');
        Map<String, Object> existing = tables.get(id);
        if (existing != null) {
            return id;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("kind", "table");
        data.put("label", displayName);
        data.put("key", key);
        tables.put(id, node(id, data));
        return id;
    }

    private Map<String, Object> node(String id, Map<String, Object> data) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("id", id);
        node.put("type", "sql");
        node.put("data", data);
        return node;
    }

    private void addEdge(List<Map<String, Object>> edges, Set<String> ids, String source, String target) {
        String id = "edge:" + source + "->" + target;
        if (!ids.add(id)) {
            return;
        }
        Map<String, Object> edge = new LinkedHashMap<>();
        edge.put("id", id);
        edge.put("source", source);
        edge.put("target", target);
        edges.add(edge);
    }

    private Parsed parse(String sql) {
        String cleaned = stripCommentsAndStrings(sql).replaceAll("\\s*\\.\\s*", ".");

        Set<String> ctes = new HashSet<>();
        Matcher cteMatcher = CTE.matcher(cleaned);
        while (cteMatcher.find()) {
            ctes.add(cteMatcher.group(1).toLowerCase(Locale.ROOT));
        }

        Set<String> inputs = new LinkedHashSet<>();
        Set<String> outputs = new LinkedHashSet<>();
        Set<String> operations = new LinkedHashSet<>();
        int statements = 0;
        int joins = 0;
        int filters = 0;
        int aggregations = 0;
        int unions = 0;

        for (String statement : cleaned.split(";")) {
            if (statement.isBlank()) {
                continue;
            }
            statements++;
            operations.add(detectOperation(statement));
            joins += countMatches(JOIN_FEATURE, statement);
            filters += countMatches(WHERE_FEATURE, statement);
            aggregations += countMatches(GROUP_FEATURE, statement);
            unions += countMatches(UNION_FEATURE, statement);
            collect(INPUT, statement, inputs, ctes);
            collect(INSERT, statement, outputs, ctes);
            collect(CREATE_TABLE, statement, outputs, ctes);
            collect(MERGE, statement, outputs, ctes);
            collect(UPDATE, statement, outputs, ctes);
            collect(DELETE, statement, outputs, ctes);
        }

        inputs.removeIf(name -> ctes.contains(name.toLowerCase(Locale.ROOT)));
        outputs.removeIf(name -> ctes.contains(name.toLowerCase(Locale.ROOT)));
        return new Parsed(statements, inputs, outputs, operations, joins, filters, aggregations, unions);
    }

    private String detectOperation(String statement) {
        if (INSERT.matcher(statement).find()) {
            return "INSERT";
        }
        if (CREATE_TABLE.matcher(statement).find()) {
            return "CREATE TABLE";
        }
        if (MERGE.matcher(statement).find()) {
            return "MERGE";
        }
        if (UPDATE.matcher(statement).find()) {
            return "UPDATE";
        }
        if (DELETE.matcher(statement).find()) {
            return "DELETE";
        }
        return "SELECT";
    }

    private int countMatches(Pattern pattern, String statement) {
        int count = 0;
        Matcher matcher = pattern.matcher(statement);
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private List<String> buildAnalysis(Parsed parsed, List<String> inputs, List<String> outputs) {
        List<String> steps = new ArrayList<>();
        String operations = parsed.operations().isEmpty()
                ? "SQL"
                : String.join("、", parsed.operations());
        steps.add("识别到 " + parsed.statements() + " 条 SQL 语句，操作类型：" + operations + "。");

        if (!inputs.isEmpty()) {
            steps.add("读取输入表：" + String.join("、", inputs) + "（FROM / JOIN）。");
        } else {
            steps.add("没有识别到 FROM / JOIN 输入表，作业可能只做 DDL。");
        }

        List<String> features = new ArrayList<>();
        if (parsed.joins() > 0) {
            features.add("JOIN 关联 " + parsed.joins() + " 处");
        }
        if (parsed.filters() > 0) {
            features.add("WHERE 过滤 " + parsed.filters() + " 处");
        }
        if (parsed.aggregations() > 0) {
            features.add("GROUP BY 聚合 " + parsed.aggregations() + " 处");
        }
        if (parsed.unions() > 0) {
            features.add("UNION 合并 " + parsed.unions() + " 处");
        }
        if (!features.isEmpty()) {
            steps.add("扫描到：" + String.join("，", features) + "。");
        }

        if (!outputs.isEmpty()) {
            steps.add("写入产出表：" + String.join("、", outputs) + "。");
        } else {
            steps.add("该作业没有识别到产出表，可能是查询型作业。");
        }

        steps.add("数据流向：" + (inputs.isEmpty() ? "外部数据源" : String.join("、", inputs))
                + " → " + (outputs.isEmpty() ? "查询结果" : String.join("、", outputs)) + "。");
        steps.add("以上结论来自工作区 SQL 的静态解析，不代表 Agent 的实时推理。");
        return steps;
    }

    private void collect(Pattern pattern, String statement, Set<String> target, Set<String> ctes) {
        Matcher matcher = pattern.matcher(statement);
        while (matcher.find()) {
            if (pattern == INPUT && skipInputPrefix(statement, matcher.start())) {
                continue;
            }
            String name = matcher.group(1);
            String first = name.split("\\.")[0].toLowerCase(Locale.ROOT);
            if (NOT_TABLES.contains(first) || ctes.contains(first)) {
                continue;
            }
            if (!Character.isLetter(name.charAt(0)) && name.charAt(0) != '_') {
                continue;
            }
            target.add(name);
        }
    }

    private boolean skipInputPrefix(String statement, int index) {
        String prefix = statement.substring(0, index).trim();
        Matcher matcher = LAST_WORD.matcher(prefix);
        return matcher.find() && FROM_PREFIX_SKIP.contains(matcher.group(1).toLowerCase(Locale.ROOT));
    }

    /**
     * Replaces comments and single-quoted literals with spaces while keeping the
     * characters of quoted identifiers, so table names survive parsing.
     */    static String stripCommentsAndStrings(String sql) {
        StringBuilder out = new StringBuilder(sql.length());
        boolean single = false;
        boolean dbl = false;
        boolean backtick = false;
        boolean lineComment = false;
        boolean blockComment = false;

        for (int i = 0; i < sql.length(); i++) {
            char c = sql.charAt(i);
            char next = i + 1 < sql.length() ? sql.charAt(i + 1) : '\0';

            if (lineComment) {
                if (c == '\n') {
                    lineComment = false;
                    out.append('\n');
                } else {
                    out.append(' ');
                }
                continue;
            }
            if (blockComment) {
                if (c == '*' && next == '/') {
                    blockComment = false;
                    out.append("  ");
                    i++;
                } else {
                    out.append(c == '\n' ? '\n' : ' ');
                }
                continue;
            }
            if (single) {
                if (c == '\'') {
                    if (next == '\'') {
                        out.append("  ");
                        i++;
                    } else {
                        single = false;
                        out.append(' ');
                    }
                } else {
                    out.append(c == '\n' ? '\n' : ' ');
                }
                continue;
            }
            if (dbl || backtick) {
                char quote = dbl ? '"' : '`';
                if (c == quote) {
                    if (next == quote) {
                        out.append(c);
                        i++;
                    } else {
                        dbl = false;
                        backtick = false;
                        out.append(' ');
                    }
                } else {
                    out.append(c);
                }
                continue;
            }
            if (c == '-' && next == '-') {
                lineComment = true;
                out.append("  ");
                i++;
                continue;
            }
            if (c == '/' && next == '*') {
                blockComment = true;
                out.append("  ");
                i++;
                continue;
            }
            if (c == '\'') {
                single = true;
                out.append(' ');
                continue;
            }
            if (c == '"') {
                dbl = true;
                out.append(' ');
                continue;
            }
            if (c == '`') {
                backtick = true;
                out.append(' ');
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    private record Parsed(int statements, Set<String> inputs, Set<String> outputs,
                          Set<String> operations, int joins, int filters,
                          int aggregations, int unions) {
    }
}
