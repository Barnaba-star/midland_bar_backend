package com.midland.bar.Bar.Catalog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Just enough of an .xlsx reader for the drinks catalog upload (owner,
 * 2026-12-04): the first sheet, its first row as headers, every later row as
 * header -> text. Shared and inline strings both work. No library: an .xlsx is
 * a zip of XML files.
 */
final class Xlsx {

    private Xlsx() {}

    /** Biggest XML part read - a 10 MB upload never unpacks to more than this. */
    private static final int MAX_PART = 60 * 1024 * 1024;

    private static final Pattern SI = Pattern.compile("<si>(.*?)</si>", Pattern.DOTALL);
    private static final Pattern T = Pattern.compile("<t[^>]*>(.*?)</t>", Pattern.DOTALL);
    private static final Pattern ROW = Pattern.compile("<row[^>]*>(.*?)</row>", Pattern.DOTALL);
    private static final Pattern CELL = Pattern.compile("<c ([^>]*?)(?:/>|>(.*?)</c>)", Pattern.DOTALL);
    private static final Pattern REF = Pattern.compile("r=\"([A-Z]+)\\d+\"");
    private static final Pattern TYPE = Pattern.compile("t=\"(\\w+)\"");
    private static final Pattern V = Pattern.compile("<v>(.*?)</v>", Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern NUM_ENTITY = Pattern.compile("&#(x?)([0-9a-fA-F]+);");

    static List<Map<String, String>> read(InputStream in) throws IOException {
        String shared = null, sheet = null;
        try (ZipInputStream zip = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                String n = e.getName();
                if (n.equals("xl/sharedStrings.xml"))
                    shared = part(zip);
                else if (n.equals("xl/worksheets/sheet1.xml"))
                    sheet = part(zip);
            }
        }
        if (sheet == null)
            throw new IOException("Si faili la Excel (.xlsx)");
        List<String> strings = new ArrayList<>();
        if (shared != null) {
            Matcher m = SI.matcher(shared);
            while (m.find()) {
                StringBuilder b = new StringBuilder();
                Matcher t = T.matcher(m.group(1));
                while (t.find())
                    b.append(t.group(1));
                strings.add(unescape(b.toString()));
            }
        }
        List<Map<Integer, String>> rows = new ArrayList<>();
        Matcher r = ROW.matcher(sheet);
        while (r.find()) {
            Map<Integer, String> row = new HashMap<>();
            Matcher c = CELL.matcher(r.group(1));
            while (c.find()) {
                Matcher ref = REF.matcher(c.group(1));
                if (!ref.find())
                    continue;
                String body = c.group(2) == null ? "" : c.group(2);
                Matcher v = V.matcher(body);
                Matcher type = TYPE.matcher(c.group(1));
                String val = v.find() ? v.group(1) : TAG.matcher(body).replaceAll("");
                if (type.find() && type.group(1).equals("s")) {
                    try {
                        val = strings.get(Integer.parseInt(val.trim()));
                    } catch (RuntimeException ex) {
                        val = "";
                    }
                } else {
                    val = unescape(val);
                }
                row.put(column(ref.group(1)), val.trim());
            }
            rows.add(row);
        }
        List<Map<String, String>> out = new ArrayList<>();
        if (rows.isEmpty())
            return out;
        Map<Integer, String> header = rows.get(0);
        for (int i = 1; i < rows.size(); i++) {
            Map<String, String> m = new HashMap<>();
            for (Map.Entry<Integer, String> h : header.entrySet())
                m.put(h.getValue().trim().toLowerCase(Locale.ROOT), rows.get(i).getOrDefault(h.getKey(), ""));
            out.add(m);
        }
        return out;
    }

    private static String part(ZipInputStream zip) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = zip.read(buf)) > 0) {
            b.write(buf, 0, n);
            if (b.size() > MAX_PART)
                throw new IOException("Faili la Excel ni kubwa mno");
        }
        return b.toString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static int column(String letters) {
        int n = 0;
        for (char ch : letters.toCharArray())
            n = n * 26 + (ch - 'A' + 1);
        return n - 1;
    }

    static String unescape(String s) {
        if (s.indexOf('&') < 0)
            return s;
        Matcher m = NUM_ENTITY.matcher(s);
        StringBuilder b = new StringBuilder();
        while (m.find()) {
            int cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16);
            m.appendReplacement(b, Matcher.quoteReplacement(new String(Character.toChars(cp))));
        }
        m.appendTail(b);
        return b.toString().replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&");
    }
}
