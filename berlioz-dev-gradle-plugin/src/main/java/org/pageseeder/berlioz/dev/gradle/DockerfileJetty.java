package org.pageseeder.berlioz.dev.gradle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Jetty configuration of a Dockerfile based on the official {@code jetty} image: the version of the
 * image and the options given to {@code start.jar} ({@code --add-modules}, {@code --add-module},
 * {@code --module} and {@code jetty.*} properties), usually in a {@code --create-start-ini} command.
 *
 * <p>Instructions are read with their line continuations, and arguments as a POSIX shell would:
 * quotes and backslashes are removed, and {@code $NAME} or {@code ${NAME}} are replaced by the
 * {@code ENV} or {@code ARG} values declared before (left as is when unknown).
 *
 * @param jettyVersion the version of the last {@code FROM jetty:<version>} image, or {@code null}
 * @param hasStartCommand whether a {@code start.jar} command was found
 * @param modules the modules added, in order
 * @param properties the {@code jetty.*} properties set, in order
 */
record DockerfileJetty(String jettyVersion, boolean hasStartCommand, Set<String> modules,
                       Map<String, String> properties) {

  private static final Pattern FROM_JETTY = Pattern.compile("(?:^|/)jetty:(\\d++(?:\\.\\d++)*+)");

  private static final Pattern VARIABLE = Pattern.compile("\\$(?:\\{([A-Za-z_]\\w*)}|([A-Za-z_]\\w*))");

  /** A string of a JSON array, with its escaped characters. */
  private static final Pattern JSON_STRING = Pattern.compile("\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\"");

  /** The shell operators that start another command. */
  private static final Set<String> COMMAND_SEPARATORS = Set.of("&&", ";", "||");

  /** Stands for an escaped {@code $} so that it is not taken for a variable. */
  private static final char ESCAPED_DOLLAR = '\u0000';

  static DockerfileJetty parse(String dockerfile) {
    Parser parser = new Parser();
    for (String instruction : instructions(dockerfile)) {
      parser.instruction(instruction);
    }
    return parser.result();
  }

  /** The state of the stage being read, and what the earlier instructions declared. */
  private static final class Parser {

    private final Map<String, String> variables = new LinkedHashMap<>();
    private final Map<String, DockerfileJetty> stages = new LinkedHashMap<>();
    private String stageName;
    private String jettyVersion;
    private boolean hasStart;
    private Set<String> modules = new LinkedHashSet<>();
    private Map<String, String> properties = new LinkedHashMap<>();

    void instruction(String instruction) {
      int space = instruction.indexOf(' ');
      String keyword = (space < 0 ? instruction : instruction.substring(0, space)).toUpperCase(Locale.ROOT);
      String rest = space < 0 ? "" : instruction.substring(space + 1).trim();
      switch (keyword) {
        case "FROM" -> from(words(rest, variables));
        case "ENV" -> env(words(rest, variables));
        case "ARG" -> arg(words(rest, variables));
        case "RUN", "CMD", "ENTRYPOINT" -> command(words(rest, variables));
        default -> {
          // Not relevant
        }
      }
    }

    DockerfileJetty result() {
      return new DockerfileJetty(jettyVersion, hasStart, modules, properties);
    }

    private void from(List<String> words) {
      if (stageName != null) {
        stages.put(stageName, new DockerfileJetty(jettyVersion, hasStart,
            new LinkedHashSet<>(modules), new LinkedHashMap<>(properties)));
      }
      String image = words.stream().filter(w -> !w.startsWith("--")).findFirst().orElse("");
      stageName = null;
      for (int i = 0; i + 1 < words.size(); i++) {
        if (words.get(i).equalsIgnoreCase("AS")) stageName = words.get(i + 1);
      }
      DockerfileJetty base = stages.get(image);
      if (base == null) {
        Matcher m = FROM_JETTY.matcher(image);
        base = new DockerfileJetty(m.find() ? m.group(1) : null, false, Set.of(), Map.of());
      }
      jettyVersion = base.jettyVersion();
      hasStart = base.hasStartCommand();
      modules = new LinkedHashSet<>(base.modules());
      properties = new LinkedHashMap<>(base.properties());
    }

    private void env(List<String> words) {
      if (words.size() >= 2 && !words.get(0).contains("=")) {
        // Legacy form: ENV NAME value
        variables.put(words.get(0), String.join(" ", words.subList(1, words.size())));
        return;
      }
      for (String word : words) {
        int eq = word.indexOf('=');
        if (eq > 0) variables.put(word.substring(0, eq), word.substring(eq + 1));
        else variables.putIfAbsent(word, "");
      }
    }

    private void arg(List<String> words) {
      for (String word : words) {
        int eq = word.indexOf('=');
        if (eq > 0) variables.put(word.substring(0, eq), word.substring(eq + 1));
      }
    }

    private void command(List<String> words) {
      int start = 0;
      while (start < words.size() && !words.get(start).endsWith("start.jar")) start++;
      if (start == words.size()) return;
      hasStart = true;
      for (String word : words.subList(start + 1, words.size())) {
        // The options end where the next command starts
        if (COMMAND_SEPARATORS.contains(word)) break;
        option(word);
      }
    }

    private void option(String word) {
      if (word.startsWith("--add-modules=") || word.startsWith("--add-module=") || word.startsWith("--module=")) {
        for (String module : word.substring(word.indexOf('=') + 1).split(",")) {
          if (!module.isBlank()) modules.add(module.trim());
        }
      } else if (word.startsWith("jetty.")) {
        int eq = word.indexOf('=');
        if (eq >= 0) properties.put(word.substring(0, eq), word.substring(eq + 1));
      }
    }
  }

  /** The instructions, with line continuations joined and comments removed. */
  private static List<String> instructions(String dockerfile) {
    List<String> instructions = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    for (String line : dockerfile.split("\\R", -1)) {
      String trimmed = line.trim();
      if (trimmed.startsWith("#")) continue;
      if (trimmed.endsWith("\\")) {
        current.append(trimmed, 0, trimmed.length() - 1).append(' ');
      } else {
        current.append(trimmed);
        if (!current.toString().isBlank()) instructions.add(current.toString().trim());
        current.setLength(0);
      }
    }
    if (!current.toString().isBlank()) instructions.add(current.toString().trim());
    return instructions;
  }

  /**
   * Splits arguments as a shell would, or a JSON array (exec form) into its strings.
   */
  static List<String> words(String text, Map<String, String> variables) {
    String trimmed = text.trim();
    if (trimmed.startsWith("[") && trimmed.endsWith("]")) return jsonStrings(trimmed);
    List<String> words = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    boolean inWord = false;
    int i = 0;
    while (i < trimmed.length()) {
      if (Character.isWhitespace(trimmed.charAt(i))) {
        if (inWord) words.add(restore(word));
        word.setLength(0);
        inWord = false;
        i++;
      } else {
        i = appendPart(trimmed, i, word, variables);
        inWord = true;
      }
    }
    if (inWord) words.add(restore(word));
    return words;
  }

  private static List<String> jsonStrings(String array) {
    List<String> strings = new ArrayList<>();
    Matcher m = JSON_STRING.matcher(array);
    while (m.find()) strings.add(m.group(1).replace("\\\"", "\"").replace("\\\\", "\\"));
    return strings;
  }

  /**
   * Appends to the word the part of it starting at the given index: quoted text, an escaped
   * character or unquoted text.
   *
   * @return the index after that part
   */
  private static int appendPart(String text, int start, StringBuilder word, Map<String, String> variables) {
    char c = text.charAt(start);
    if (c == '\'') return appendSingleQuoted(text, start, word);
    if (c == '"') return appendDoubleQuoted(text, start, word, variables);
    if (c == '\\') {
      // A backslash at the end is dropped
      if (start + 1 < text.length()) word.append(escaped(text.charAt(start + 1)));
      return start + 2;
    }
    return appendUnquoted(text, start, word, variables);
  }

  private static int appendSingleQuoted(String text, int start, StringBuilder word) {
    int end = text.indexOf('\'', start + 1);
    if (end < 0) end = text.length();
    word.append(text, start + 1, end);
    return end + 1;
  }

  private static int appendDoubleQuoted(String text, int start, StringBuilder word, Map<String, String> variables) {
    StringBuilder quoted = new StringBuilder();
    int j = start + 1;
    while (j < text.length() && text.charAt(j) != '"') {
      char q = text.charAt(j);
      if (q == '\\' && j + 1 < text.length() && "$`\"\\".indexOf(text.charAt(j + 1)) >= 0) {
        quoted.append(escaped(text.charAt(j + 1)));
        j += 2;
      } else {
        quoted.append(q);
        j++;
      }
    }
    word.append(expand(quoted.toString(), variables));
    return j + 1;
  }

  /** Unquoted text up to the next special character, with its variables expanded. */
  private static int appendUnquoted(String text, int start, StringBuilder word, Map<String, String> variables) {
    int end = start;
    while (end < text.length() && "'\"\\".indexOf(text.charAt(end)) < 0 && !Character.isWhitespace(text.charAt(end))) {
      end++;
    }
    word.append(expand(text.substring(start, end), variables));
    return end;
  }

  private static char escaped(char c) {
    return c == '$' ? ESCAPED_DOLLAR : c;
  }

  private static String expand(String text, Map<String, String> variables) {
    Matcher m = VARIABLE.matcher(text);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      String value = variables.get(m.group(m.group(1) != null ? 1 : 2));
      m.appendReplacement(out, Matcher.quoteReplacement(value != null ? value : m.group()));
    }
    m.appendTail(out);
    return out.toString();
  }

  private static String restore(StringBuilder word) {
    return word.toString().replace(ESCAPED_DOLLAR, '$');
  }

}
