/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.infrastructure.dataqueries.service;

import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.fineract.infrastructure.core.exception.PlatformApiDataValidationException;
import org.springframework.jdbc.core.SqlParameterValue;

/**
 * Turns the <code>${name}</code> placeholders of stored report / parameter SQL into JDBC <code>?</code> markers and
 * collects the request values as bind arguments, so that request values are never part of the SQL text.
 * <ul>
 * <li><code>'${name}'</code> and <code>"${name}"</code> become a single bound value.</li>
 * <li>A placeholder inside a longer literal (e.g. <code>'%${name}%'</code>) becomes
 * <code>concat('%', ?, '%')</code>.</li>
 * <li>A bare <code>${name}</code> becomes a single bound value, or one marker per item when the value is a
 * comma-separated list of literals such as <code>'Client Listing','Active Loans'</code> (used with
 * <code>in(...)</code>).</li>
 * </ul>
 * On PostgreSQL whole values are bound with an unspecified type so the server infers the type from the context, as it
 * does for a quoted literal; parts of a longer literal are bound as text.
 */
public final class ReportSqlParameterBinder {

    private static final String PLACEHOLDER_START = "${";
    private static final Pattern PLACEHOLDER_NAME = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final String NUMBER = "-?\\d+(?:\\.\\d+)?";
    private static final String QUOTED = "'(?:[^']|'')*'";
    private static final Pattern BARE_VALUE = Pattern.compile(
            "(?i)true|false|\\d{4}-\\d{2}-\\d{2}|\\s*(?:" + QUOTED + "|" + NUMBER + ")(?:\\s*,\\s*(?:" + QUOTED + "|" + NUMBER + "))*\\s*");
    private static final Pattern TYPED_LITERAL_PREFIX = Pattern.compile("(?i)\\b(date|timestamp)\\s+$");

    public record BoundSql(String sql, Object[] args) {
    }

    private final Map<String, String> values;
    private final boolean postgres;
    private final StringBuilder out = new StringBuilder();
    private final List<Object> args = new ArrayList<>();

    private ReportSqlParameterBinder(final Map<String, String> values, final boolean postgres) {
        this.values = values;
        this.postgres = postgres;
    }

    /**
     * @param sql
     *            stored SQL containing <code>${name}</code> placeholders
     * @param values
     *            values by bare placeholder name (without <code>${</code> and <code>}</code>)
     * @param postgres
     *            whether the target database is PostgreSQL
     */
    public static BoundSql bind(final String sql, final Map<String, String> values, final boolean postgres) {
        final ReportSqlParameterBinder binder = new ReportSqlParameterBinder(values, postgres);
        binder.parse(sql);
        return new BoundSql(binder.out.toString(), binder.args.toArray());
    }

    private void parse(final String sql) {
        final int length = sql.length();
        int i = 0;
        while (i < length) {
            final char c = sql.charAt(i);
            if (c == '\'' || c == '"') {
                final int end = findLiteralEnd(sql, i, c);
                appendLiteral(sql.substring(i, end), c);
                i = end;
            } else if (c == '`') {
                i = copyUntil(sql, i, sql.indexOf('`', i + 1), 1);
            } else if (sql.startsWith("--", i)) {
                i = copyUntil(sql, i, sql.indexOf('\n', i), 1);
            } else if (sql.startsWith("/*", i)) {
                i = copyUntil(sql, i, sql.indexOf("*/", i + 2), 2);
            } else if (sql.startsWith(PLACEHOLDER_START, i) && placeholderNameAt(sql, i) != null) {
                final String name = placeholderNameAt(sql, i);
                if (!out.isEmpty() && (Character.isLetterOrDigit(out.charAt(out.length() - 1)) || out.charAt(out.length() - 1) == '_')) {
                    appendDigitsToToken(name);
                } else {
                    appendBareValue(name);
                }
                i += name.length() + 3;
            } else {
                out.append(c);
                i++;
            }
        }
    }

    private int copyUntil(final String sql, final int start, final int terminatorIndex, final int terminatorLength) {
        final int end = terminatorIndex < 0 ? sql.length() : terminatorIndex + terminatorLength;
        out.append(sql, start, end);
        return end;
    }

    /** Returns the index just after the closing quote (or the end of the SQL for an unterminated literal). */
    private int findLiteralEnd(final String sql, final int start, final char quote) {
        int i = start + 1;
        while (i < sql.length()) {
            final char c = sql.charAt(i);
            if (c == '\\' && !postgres) {
                i += 2;
            } else if (c == quote) {
                if (i + 1 < sql.length() && sql.charAt(i + 1) == quote) {
                    i += 2;
                } else {
                    return i + 1;
                }
            } else {
                i++;
            }
        }
        return sql.length();
    }

    private static String placeholderNameAt(final String sql, final int start) {
        final int close = sql.indexOf('}', start + 2);
        if (close < 0) {
            return null;
        }
        final String name = sql.substring(start + 2, close);
        return PLACEHOLDER_NAME.matcher(name).matches() ? name : null;
    }

    private void appendLiteral(final String literal, final char quote) {
        final boolean terminated = literal.length() >= 2 && literal.charAt(literal.length() - 1) == quote;
        if (!terminated || !literal.contains(PLACEHOLDER_START)) {
            out.append(literal);
            return;
        }
        final String body = literal.substring(1, literal.length() - 1);
        final List<String> parts = new ArrayList<>();
        final StringBuilder segment = new StringBuilder();
        int i = 0;
        while (i < body.length()) {
            final String name = body.startsWith(PLACEHOLDER_START, i) ? placeholderNameAt(body, i) : null;
            if (name == null) {
                segment.append(body.charAt(i));
                i++;
                continue;
            }
            if (!segment.isEmpty()) {
                parts.add("'" + toSingleQuotedBody(segment.toString(), quote) + "'");
                segment.setLength(0);
            }
            parts.add("?");
            args.add(requireValue(name));
            i += name.length() + 3;
        }
        if (!segment.isEmpty()) {
            parts.add("'" + toSingleQuotedBody(segment.toString(), quote) + "'");
        }
        if (parts.size() == 1 && "?".equals(parts.get(0))) {
            // the whole literal is the placeholder: bind it like a bare value so the database infers its type
            appendMarker();
            final Object value = args.get(args.size() - 1);
            args.set(args.size() - 1, postgres ? new SqlParameterValue(Types.OTHER, value) : value);
        } else if (parts.size() == 1) {
            out.append(literal);
        } else {
            out.append("concat(").append(String.join(", ", parts)).append(')');
        }
    }

    private static String toSingleQuotedBody(final String rawBody, final char quote) {
        if (quote == '\'') {
            return rawBody;
        }
        return rawBody.replace("\"\"", "\"").replace("'", "''");
    }

    // a placeholder glued to a preceding token (e.g. 9${fromX}) can only be extended with digits, not bound
    private void appendDigitsToToken(final String name) {
        final String value = requireValue(name);
        if (!value.matches("\\d+")) {
            throw new PlatformApiDataValidationException("validation.msg.report.parameter.invalid",
                    "Report parameter R_" + name + " must be a whole number", "R_" + name);
        }
        out.append(value);
    }

    private void appendBareValue(final String name) {
        final String value = requireValue(name).trim();
        if (!BARE_VALUE.matcher(value).matches()) {
            throw new PlatformApiDataValidationException("validation.msg.report.parameter.invalid",
                    "Report parameter R_" + name + " must be a number, a date or a list of quoted values", "R_" + name);
        }
        final List<String> list = parseLiteralList(value);
        final List<String> items = list == null ? List.of(value) : list;
        for (int i = 0; i < items.size(); i++) {
            if (i == 0) {
                appendMarker();
            } else {
                out.append(", ?");
            }
            args.add(postgres ? new SqlParameterValue(Types.OTHER, items.get(i)) : items.get(i));
        }
    }

    private void appendMarker() {
        final Matcher typedLiteral = TYPED_LITERAL_PREFIX.matcher(out).region(Math.max(0, out.length() - 20), out.length())
                .useTransparentBounds(true);
        if (typedLiteral.find()) {
            final String type = typedLiteral.group(1);
            out.setLength(typedLiteral.start());
            out.append("cast(? as ").append(type).append(')');
        } else {
            out.append('?');
        }
    }

    /**
     * Parses a comma-separated list of single-quoted or plain items. Returns null when the value is a single plain item
     * or is not such a list, in which case it is bound as one value.
     */
    private static List<String> parseLiteralList(final String value) {
        if (value.indexOf(',') < 0 && !value.trim().startsWith("'")) {
            return null;
        }
        final List<String> items = new ArrayList<>();
        int i = 0;
        final int length = value.length();
        while (true) {
            while (i < length && Character.isWhitespace(value.charAt(i))) {
                i++;
            }
            final StringBuilder item = new StringBuilder();
            final boolean quoted = i < length && value.charAt(i) == '\'';
            if (quoted) {
                i++;
                boolean closed = false;
                while (i < length) {
                    final char c = value.charAt(i);
                    if (c == '\'') {
                        if (i + 1 < length && value.charAt(i + 1) == '\'') {
                            item.append('\'');
                            i += 2;
                            continue;
                        }
                        i++;
                        closed = true;
                        break;
                    }
                    item.append(c);
                    i++;
                }
                if (!closed) {
                    return null;
                }
                while (i < length && Character.isWhitespace(value.charAt(i))) {
                    i++;
                }
            } else {
                while (i < length && value.charAt(i) != ',') {
                    if (value.charAt(i) == '\'') {
                        return null;
                    }
                    item.append(value.charAt(i));
                    i++;
                }
                if (item.toString().isBlank()) {
                    return null;
                }
            }
            items.add(quoted ? item.toString() : item.toString().trim());
            if (i >= length) {
                return items;
            }
            if (value.charAt(i) != ',') {
                return null;
            }
            i++;
        }
    }

    private String requireValue(final String name) {
        final String value = values.get(name);
        if (value == null) {
            throw new PlatformApiDataValidationException("validation.msg.report.parameter.missing",
                    "Report parameter R_" + name + " is required", "R_" + name);
        }
        return value;
    }
}
