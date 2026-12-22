package vip.changpeng.nl2sql.trigger.http.admin;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** 最小可用的 xlsx 读写（单工作表，无样式）。 */
final class SimpleXlsx {

    private SimpleXlsx() {
    }

    /** 生成单表 xlsx。 */
    static byte[] write(List<String> headers, List<List<String>> rows) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(out)) {
                put(zip, "[Content_Types].xml", contentTypes());
                put(zip, "_rels/.rels", rootRels());
                put(zip, "xl/workbook.xml", workbook());
                put(zip, "xl/_rels/workbook.xml.rels", workbookRels());
                put(zip, "xl/worksheets/sheet1.xml", sheet(headers, rows));
            }
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("生成 Excel 失败：" + e.getMessage(), e);
        }
    }

    /** 读第一张表，返回"行 × 列"的字符串矩阵（含表头行）。 */
    static List<List<String>> read(byte[] bytes) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("文件不是有效的 xlsx（读取压缩包失败）", e);
        }
        byte[] sheetBytes = entries.get("xl/worksheets/sheet1.xml");
        if (sheetBytes == null) {
            throw new IllegalArgumentException("xlsx 里没有工作表（只支持单表文件）");
        }
        List<String> shared = entries.containsKey("xl/sharedStrings.xml")
                ? sharedStrings(entries.get("xl/sharedStrings.xml")) : List.of();
        return rows(sheetBytes, shared);
    }

    // 写

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static String contentTypes() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
                  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
                </Types>
                """;
    }

    private static String rootRels() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
                </Relationships>
                """;
    }

    private static String workbook() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                          xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <sheets><sheet name="Sheet1" sheetId="1" r:id="rId1"/></sheets>
                </workbook>
                """;
    }

    private static String workbookRels() {
        return """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
                </Relationships>
                """;
    }

    private static String sheet(List<String> headers, List<List<String>> rows) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        int r = 1;
        if (headers != null && !headers.isEmpty()) {
            sb.append(row(r++, headers));
        }
        if (rows != null) {
            for (List<String> row : rows) {
                sb.append(row(r++, row));
            }
        }
        sb.append("</sheetData></worksheet>");
        return sb.toString();
    }

    private static String row(int rowNum, List<String> cells) {
        StringBuilder sb = new StringBuilder();
        sb.append("<row r=\"").append(rowNum).append("\">");
        for (int i = 0; i < cells.size(); i++) {
            String ref = column(i) + rowNum;
            sb.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                    .append(escape(cells.get(i)))
                    .append("</t></is></c>");
        }
        sb.append("</row>");
        return sb.toString();
    }

    private static String column(int index) {
        StringBuilder sb = new StringBuilder();
        int n = index;
        do {
            sb.insert(0, (char) ('A' + n % 26));
            n = n / 26 - 1;
        } while (n >= 0);
        return sb.toString();
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }

    // 读

    private static List<String> sharedStrings(byte[] xml) {
        List<String> out = new ArrayList<>();
        for (Element si : elements(xml, "si")) {
            out.add(textOf(si));
        }
        return out;
    }

    private static List<List<String>> rows(byte[] xml, List<String> shared) {
        List<List<String>> out = new ArrayList<>();
        for (Element row : elements(xml, "row")) {
            NodeList cells = row.getElementsByTagName("c");
            List<String> line = new ArrayList<>();
            for (int i = 0; i < cells.getLength(); i++) {
                Element cell = (Element) cells.item(i);
                int index = columnIndex(cell.getAttribute("r"));
                while (line.size() < index) {
                    line.add("");
                }
                String type = cell.getAttribute("t");
                String value;
                if ("s".equals(type)) {
                    int idx = parseInt(textOfFirst(cell, "v"));
                    value = idx >= 0 && idx < shared.size() ? shared.get(idx) : "";
                } else if ("inlineStr".equals(type)) {
                    value = textOf(cell);
                } else {
                    value = textOfFirst(cell, "v");
                }
                if (line.size() == index) {
                    line.add(value);
                } else {
                    line.set(index, value);
                }
            }
            out.add(line);
        }
        return out;
    }

    private static List<Element> elements(byte[] xml, String tag) {
        List<Element> out = new ArrayList<>();
        try {
            Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml));
            NodeList list = doc.getElementsByTagName(tag);
            for (int i = 0; i < list.getLength(); i++) {
                out.add((Element) list.item(i));
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("xlsx 内容无法解析：" + e.getMessage(), e);
        }
        return out;
    }

    private static String textOf(Element element) {
        StringBuilder sb = new StringBuilder();
        NodeList texts = element.getElementsByTagName("t");
        for (int i = 0; i < texts.getLength(); i++) {
            sb.append(texts.item(i).getTextContent());
        }
        return sb.toString();
    }

    private static String textOfFirst(Element element, String tag) {
        NodeList list = element.getElementsByTagName(tag);
        return list.getLength() == 0 ? "" : list.item(0).getTextContent();
    }

    /** "B7" → 1（0 基列号）；取不到字母时回 0 */
    private static int columnIndex(String ref) {
        int index = 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = ref.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                index = index * 26 + (c - 'A' + 1);
            } else if (c >= 'a' && c <= 'z') {
                index = index * 26 + (c - 'a' + 1);
            } else {
                break;
            }
        }
        return Math.max(0, index - 1);
    }

    private static int parseInt(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
