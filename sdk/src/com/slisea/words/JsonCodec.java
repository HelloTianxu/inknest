package com.slisea.words;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small strict JSON codec. No external dependencies; deliberately bounded. */
final class JsonCodec {
    private static final int MAX_CHARS = 512 * 1024;
    private final String text;
    private int at;
    private int values;

    private JsonCodec(String text) { this.text = text; }

    static Object parse(String text) throws IOException {
        if (text == null || text.length() > MAX_CHARS) throw invalid();
        JsonCodec parser = new JsonCodec(text);
        Object value = parser.value(0);
        parser.space();
        if (parser.at != text.length()) throw invalid();
        return value;
    }

    static String quote(String value) {
        if (value == null) throw new IllegalArgumentException("Missing JSON string");
        StringBuilder out = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) {
                out.append("\\u");
                String hex = Integer.toHexString(c);
                for (int j = hex.length(); j < 4; j++) out.append('0');
                out.append(hex);
            } else if (Character.isHighSurrogate(c)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i)))
                    throw new IllegalArgumentException("Invalid Unicode string");
                out.append(c).append(value.charAt(i));
            } else if (Character.isLowSurrogate(c)) {
                throw new IllegalArgumentException("Invalid Unicode string");
            } else out.append(c);
        }
        return out.append('"').toString();
    }

    private Object value(int depth) throws IOException {
        if (depth > 32 || ++values > 50000) throw invalid();
        space();
        if (at == text.length()) throw invalid();
        char c = text.charAt(at);
        if (c == '"') return string();
        if (c == '{') {
            at++;
            Map<String, Object> object = new LinkedHashMap<String, Object>();
            space();
            if (take('}')) return object;
            do {
                space();
                if (at == text.length() || text.charAt(at) != '"') throw invalid();
                String key = string();
                space();
                if (!take(':') || object.containsKey(key)) throw invalid();
                object.put(key, value(depth + 1));
                space();
                if (take('}')) return object;
            } while (take(','));
            throw invalid();
        }
        if (c == '[') {
            at++;
            List<Object> array = new ArrayList<Object>();
            space();
            if (take(']')) return array;
            do {
                array.add(value(depth + 1));
                space();
                if (take(']')) return array;
            } while (take(','));
            throw invalid();
        }
        if (literal("true")) return Boolean.TRUE;
        if (literal("false")) return Boolean.FALSE;
        if (literal("null")) return null;
        int start = at;
        take('-');
        if (!take('0')) {
            if (at == text.length() || text.charAt(at) < '1' || text.charAt(at) > '9') throw invalid();
            digits();
        }
        if (take('.')) {
            int first = at;
            digits();
            if (first == at) throw invalid();
        }
        if (take('e') || take('E')) {
            if (!take('+')) take('-');
            int first = at;
            digits();
            if (first == at) throw invalid();
        }
        if (at - start > 128) throw invalid();
        try { return new BigDecimal(text.substring(start, at)); }
        catch (NumberFormatException e) { throw invalid(); }
    }

    private String string() throws IOException {
        at++;
        StringBuilder out = new StringBuilder();
        while (at < text.length()) {
            char c = text.charAt(at++);
            if (c == '"') {
                String result = out.toString();
                for (int i = 0; i < result.length(); i++) {
                    char u = result.charAt(i);
                    if (Character.isHighSurrogate(u)) {
                        if (++i >= result.length() || !Character.isLowSurrogate(result.charAt(i))) throw invalid();
                    } else if (Character.isLowSurrogate(u)) throw invalid();
                }
                return result;
            }
            if (c < 32) throw invalid();
            if (c == '\\') {
                if (at == text.length()) throw invalid();
                c = text.charAt(at++);
                switch (c) {
                    case '"': case '\\': case '/': break;
                    case 'b': c = '\b'; break;
                    case 'f': c = '\f'; break;
                    case 'n': c = '\n'; break;
                    case 'r': c = '\r'; break;
                    case 't': c = '\t'; break;
                    case 'u':
                        if (at + 4 > text.length()) throw invalid();
                        int code = 0;
                        for (int i = 0; i < 4; i++) {
                            char hex = text.charAt(at++);
                            int n = hex >= '0' && hex <= '9' ? hex - '0'
                                : hex >= 'a' && hex <= 'f' ? hex - 'a' + 10
                                : hex >= 'A' && hex <= 'F' ? hex - 'A' + 10 : -1;
                            if (n < 0) throw invalid();
                            code = (code << 4) | n;
                        }
                        c = (char) code;
                        break;
                    default: throw invalid();
                }
            }
            out.append(c);
        }
        throw invalid();
    }

    private void digits() {
        while (at < text.length() && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++;
    }
    private boolean literal(String s) {
        if (!text.startsWith(s, at)) return false;
        at += s.length();
        return true;
    }
    private boolean take(char c) {
        if (at == text.length() || text.charAt(at) != c) return false;
        at++;
        return true;
    }
    private void space() {
        while (at < text.length()) {
            char c = text.charAt(at);
            if (c != ' ' && c != '\n' && c != '\r' && c != '\t') break;
            at++;
        }
    }
    private static IOException invalid() { return new IOException("AI response contains invalid JSON"); }
}
