package com.laoban.media.infrastructure.validation;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Bounded SVG path profile for Hanzi Writer; no XML or executable content. */
final class SvgStrokePath {
    private static final Pattern TOKEN = Pattern.compile(
        "[MmLlHhVvCcSsQqTtAaZz]|[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[Ee][+-]?[0-9]+)?");

    private SvgStrokePath() {}

    static boolean valid(String path) {
        if (path == null || path.length() > 32768) {
            return false;
        }
        var matcher = TOKEN.matcher(path);
        var tokens = new ArrayList<String>();
        int end = 0;
        while (matcher.find()) {
            String gap = path.substring(end, matcher.start());
            if (!gap.matches("[ \\t\\r\\n]*(?:,[ \\t\\r\\n]*)?")) {
                return false;
            }
            String token = matcher.group();
            if (gap.contains(",") && (tokens.isEmpty() || command(tokens.getLast()) || command(token))) {
                return false;
            }
            tokens.add(token);
            end = matcher.end();
        }
        if (!path.substring(end).matches("[ \\t\\r\\n]*") || tokens.isEmpty()
                || !(tokens.getFirst().equals("M") || tokens.getFirst().equals("m"))) {
            return false;
        }
        int index = 0;
        boolean drawn = false;
        while (index < tokens.size()) {
            String token = tokens.get(index++);
            if (!command(token)) {
                return false;
            }
            char kind = Character.toUpperCase(token.charAt(0));
            int arity = switch (kind) {
                case 'M', 'L', 'T' -> 2;
                case 'H', 'V' -> 1;
                case 'C' -> 6;
                case 'S', 'Q' -> 4;
                case 'A' -> 7;
                case 'Z' -> 0;
                default -> -1;
            };
            int begin = index;
            while (index < tokens.size() && !command(tokens.get(index))) {
                index++;
            }
            int count = index - begin;
            if (arity == 0) {
                if (count != 0) {
                    return false;
                }
                continue;
            }
            if (arity < 0 || count == 0 || count % arity != 0
                    || !coordinates(tokens.subList(begin, index), kind)) {
                return false;
            }
            drawn |= kind != 'M' || count > 2;
        }
        return drawn;
    }

    private static boolean command(String token) {
        return token.length() == 1 && Character.isLetter(token.charAt(0));
    }

    private static boolean coordinates(List<String> tokens, char kind) {
        for (int i = 0; i < tokens.size(); i++) {
            String token = tokens.get(i);
            double value;
            try {
                value = Double.parseDouble(token);
            } catch (NumberFormatException invalid) {
                return false;
            }
            if (!Double.isFinite(value) || Math.abs(value) > 10000) {
                return false;
            }
            if (kind == 'A') {
                int field = i % 7;
                if ((field == 0 || field == 1) && value < 0) {
                    return false;
                }
                if ((field == 3 || field == 4) && !(token.equals("0") || token.equals("1"))) {
                    return false;
                }
            }
        }
        return true;
    }
}
