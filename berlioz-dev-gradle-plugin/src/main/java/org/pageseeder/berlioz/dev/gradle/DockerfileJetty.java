package org.pageseeder.berlioz.dev.gradle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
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

  private static final Pattern FROM_JETTY = Pattern.compile("(?:^|/)jetty:(\\d+(?:\\.\\d+)*)");

  private static final Pattern VARIABLE = Pattern.compile("\\$(?:\\{([A-Za-z_][A-Za-z0-9_]*)}|([A-Za-z_][A-Za-z0-9_]*))");

  static DockerfileJetty parse(String dockerfile) {
    String jettyVersion = null;
    boolean hasStart = false;
    Set<String> modules = new LinkedHashSet<>();
    Map<String, String> properties = new LinkedHashMap<>();
    Map<String, String> variables = new LinkedHashMap<>();
    Map<String, DockerfileJetty> stages = new LinkedHashMap<>();
    String stageName = null;
    for (String instruction : instructions(dockerfile)) {
      int space = instruction.indexOf(' ');
      String keyword = (space < 0 ? instruction : instruction.substring(0, space)).toUpperCase();
      String rest = space < 0 ? "" : instruction.substring(space + 1).trim();
      switch (keyword) {
        case "FROM" -> {
          if (stageName != null) {
            stages.put(stageName, new DockerfileJetty(jettyVersion, hasStart,
                new LinkedHashSet<>(modules), new LinkedHashMap<>(properties)));
          }
          List<String> words = words(rest, variables);
          String image = words.stream().filter(w -> !w.startsWith("--")).findFirst().orElse("");
          stageName = null;
          for (int i = 0; i + 1 < words.size(); i++) {
            if (words.get(i).equalsIgnoreCase("AS")) stageName = words.get(i + 1);
          }
          DockerfileJetty base = stages.get(image);
          Matcher m = FROM_JETTY.matcher(image);
          jettyVersion = base != null ? base.jettyVersion() : m.find() ? m.group(1) : null;
          hasStart = base != null && base.hasStartCommand();
          modules = new LinkedHashSet<>(base == null ? Set.of() : base.modules());
          properties = new LinkedHashMap<>(base == null ? Map.of() : base.properties());
        }
        case "ENV", "ARG" -> {
          List<String> words = words(rest, variables);
          if ("ENV".equals(keyword) && words.size() >= 2 && !words.get(0).contains("=")) {
            // Legacy form: ENV NAME value
            variables.put(words.get(0), String.join(" ", words.subList(1, words.size())));
          } else {
            for (String word : words) {
              int eq = word.indexOf('=');
              if (eq > 0) variables.put(word.substring(0, eq), word.substring(eq + 1));
              else if ("ENV".equals(keyword)) variables.putIfAbsent(word, "");
            }
          }
        }
        case "RUN", "CMD", "ENTRYPOINT" -> {
          List<String> words = words(rest, variables);
          int start = -1;
          for (int i = 0; i < words.size(); i++) {
            if (words.get(i).endsWith("start.jar")) {
              start = i;
              break;
            }
          }
          if (start < 0) continue;
          hasStart = true;
          for (String word : words.subList(start + 1, words.size())) {
            // Another command chained with && or ;
            if (word.equals("&&") || word.equals(";") || word.equals("||")) break;
            String option = word.startsWith("--add-modules=") || word.startsWith("--add-module=")
                || word.startsWith("--module=") ? word.substring(word.indexOf('=') + 1) : null;
            if (option != null) {
              for (String module : option.split(",")) {
                if (!module.isBlank()) modules.add(module.trim());
              }
            } else if (word.startsWith("jetty.") && word.indexOf('=') > 0) {
              int eq = word.indexOf('=');
              properties.put(word.substring(0, eq), word.substring(eq + 1));
            }
          }
        }
        default -> {
          // Not relevant
        }
      }
    }
    return new DockerfileJetty(jettyVersion, hasStart, modules, properties);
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
    if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
      List<String> words = new ArrayList<>();
      Matcher m = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(trimmed);
      while (m.find()) words.add(m.group(1).replace("\\\"", "\"").replace("\\\\", "\\"));
      return words;
    }
    List<String> words = new ArrayList<>();
    StringBuilder word = new StringBuilder();
    boolean inWord = false;
    for (int i = 0; i < trimmed.length(); i++) {
      char c = trimmed.charAt(i);
      if (c == '\'') {
        int end = trimmed.indexOf('\'', i + 1);
        if (end < 0) end = trimmed.length();
        word.append(trimmed, i + 1, end);
        i = end;
        inWord = true;
      } else if (c == '"') {
        StringBuilder quoted = new StringBuilder();
        int j = i + 1;
        for (; j < trimmed.length() && trimmed.charAt(j) != '"'; j++) {
          char q = trimmed.charAt(j);
          if (q == '\\' && j + 1 < trimmed.length() && "$`\"\\".indexOf(trimmed.charAt(j + 1)) >= 0) {
            // An escaped $ is kept as a placeholder so that it is not taken for a variable
            quoted.append(trimmed.charAt(j + 1) == '$' ? '\u0000' : trimmed.charAt(j + 1));
            j++;
          } else {
            quoted.append(q);
          }
        }
        word.append(expand(quoted.toString(), variables));
        i = j;
        inWord = true;
      } else if (c == '\\' && i + 1 < trimmed.length()) {
        char next = trimmed.charAt(++i);
        word.append(next == '$' ? '\u0000' : next);
        inWord = true;
      } else if (Character.isWhitespace(c)) {
        if (inWord) words.add(restore(word));
        word.setLength(0);
        inWord = false;
      } else {
        // Unquoted text up to the next special character, with its variables expanded
        int j = i;
        while (j < trimmed.length() && "'\"\\".indexOf(trimmed.charAt(j)) < 0
            && !Character.isWhitespace(trimmed.charAt(j))) j++;
        word.append(expand(trimmed.substring(i, j), variables));
        i = j - 1;
        inWord = true;
      }
    }
    if (inWord) words.add(restore(word));
    return words;
  }

  private static String expand(String text, Map<String, String> variables) {
    Matcher m = VARIABLE.matcher(text);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      String name = m.group(1) != null ? m.group(1) : m.group(2);
      String value = variables.get(name);
      m.appendReplacement(out, Matcher.quoteReplacement(value != null ? value : m.group()));
    }
    m.appendTail(out);
    return out.toString();
  }

  private static String restore(StringBuilder word) {
    return word.toString().replace('\u0000', '$');
  }

}
