package com.flowforge.engine;

import org.xml.sax.Attributes;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Streaming OOXML (.xlsx) worksheet reader behind the TaskHandler contract. */
public final class XlsxExtractHandler implements TaskHandler {
    private static final long MAX_XML_ENTRY_BYTES = 100L * 1024L * 1024L;

    @Override public String taskType() { return "xlsx"; }

    @Override public void validateConfig(Map<String, Object> config) {
        TaskHandler.rejectUnsupportedFields(config, Set.of("endpoint", "sheetName", "sheetIndex", "headerRow"), taskType());
        Object endpoint = config.get("endpoint");
        if (endpoint != null && !(endpoint instanceof String)) {
            throw new IllegalArgumentException("XLSX endpoint must be a string");
        }
        if (endpoint instanceof String value && !value.isBlank() && !value.equals("local://upload")) {
            throw new IllegalArgumentException("Unsupported xlsx source '" + value + "'; upload an .xlsx file at run time or use local://upload");
        }
        Object sheetName = config.get("sheetName");
        if (sheetName != null && (!(sheetName instanceof String s) || s.isBlank())) {
            throw new IllegalArgumentException("XLSX sheetName must be a non-empty string");
        }
        positiveInt(config, "sheetIndex", 1, 500);
        positiveInt(config, "headerRow", 1, 10000);
    }

    private static void positiveInt(Map<String, Object> config, String key, int min, int max) {
        if (!config.containsKey(key) || config.get(key) == null) return;
        Object val = config.get(key);
        if (!(val instanceof Number n) || n.doubleValue() != n.intValue() || n.intValue() < min || n.intValue() > max) {
            throw new IllegalArgumentException("XLSX " + key + " must be an integer between " + min + " and " + max);
        }
    }

    @Override public TaskOutput execute(TaskExecutionRequest request) throws Exception {
        if (!request.getDependencyOutputs().isEmpty()) {
            throw new IllegalStateException("XLSX extract is an input task and cannot consume upstream records");
        }
        Path xlsxFile = request.getContext().getBinaryInputFile();
        if (xlsxFile == null || !Files.exists(xlsxFile)) {
            throw new IllegalArgumentException("An .xlsx workbook file is required when running an xlsx task");
        }
        validateWorkbookSignature(xlsxFile);

        Map<String, Object> config = request.getConfig();
        String requestedSheetName = config.get("sheetName") instanceof String s ? s.trim() : null;
        int requestedSheetIndex = config.get("sheetIndex") instanceof Number n ? n.intValue() : 1;
        int headerRow = config.get("headerRow") instanceof Number n ? n.intValue() : 1;

        try (ZipFile zip = new ZipFile(xlsxFile.toFile())) {
            List<SheetRef> sheets = readSheets(zip);
            if (sheets.isEmpty()) {
                throw new IllegalArgumentException("Workbook contains no worksheets");
            }
            SheetRef targetSheet = selectSheet(sheets, requestedSheetName, requestedSheetIndex);
            List<String> sharedStrings = readSharedStrings(zip);
            ZipEntry sheetEntry = zip.getEntry(targetSheet.targetPath);
            if (sheetEntry == null) {
                throw new IllegalArgumentException("Worksheet XML entry not found: " + targetSheet.targetPath);
            }

            List<String> headers = new ArrayList<>();
            final TaskExecutionContext.RecordSink[] sinkRef = new TaskExecutionContext.RecordSink[1];
            try (InputStream stream = boundedStream(zip, sheetEntry)) {
                SAXParser parser = secureSaxParser();
                parser.parse(stream, new DefaultHandler() {
                    private int currentRowNum = 0;
                    private String currentColRef = null;
                    private String currentCellType = null;
                    private boolean readingValue = false;
                    private boolean readingInline = false;
                    private final StringBuilder cellText = new StringBuilder();
                    private final Map<Integer, String> rowCells = new TreeMap<>();
                    private int maxColIndex = -1;

                    @Override public void startElement(String uri, String localName, String qName, Attributes attrs) {
                        String name = localName(qName);
                        if ("row".equals(name)) {
                            String r = attrs.getValue("r");
                            currentRowNum = (r != null && !r.isBlank()) ? Integer.parseInt(r) : (currentRowNum + 1);
                            rowCells.clear();
                            maxColIndex = -1;
                        } else if ("c".equals(name)) {
                            currentColRef = attrs.getValue("r");
                            currentCellType = attrs.getValue("t");
                            cellText.setLength(0);
                        } else if ("v".equals(name)) {
                            readingValue = true;
                            cellText.setLength(0);
                        } else if ("is".equals(name)) {
                            readingInline = true;
                            cellText.setLength(0);
                        } else if ("t".equals(name) && readingInline) {
                            readingValue = true;
                        }
                    }

                    @Override public void characters(char[] ch, int start, int length) {
                        if (readingValue) cellText.append(ch, start, length);
                    }

                    @Override public void endElement(String uri, String localName, String qName) {
                        String name = localName(qName);
                        if ("v".equals(name) || ("t".equals(name) && readingInline)) {
                            readingValue = false;
                        } else if ("is".equals(name)) {
                            readingInline = false;
                        } else if ("c".equals(name)) {
                            int colIdx = currentColRef != null ? parseColumnIndex(currentColRef) : (maxColIndex + 1);
                            maxColIndex = Math.max(maxColIndex, colIdx);
                            String raw = cellText.toString();
                            String resolved = resolveCellValue(currentCellType, raw, sharedStrings);
                            rowCells.put(colIdx, resolved);
                        } else if ("row".equals(name)) {
                            if (currentRowNum < headerRow || rowCells.isEmpty()) return;
                            if (currentRowNum == headerRow) {
                                int colCount = maxColIndex + 1;
                                Set<String> unique = new HashSet<>();
                                for (int c = 0; c < colCount; c++) {
                                    String h = Objects.toString(rowCells.get(c), "").trim();
                                    if (h.isEmpty()) throw new IllegalArgumentException("XLSX header row " + headerRow + " contains an empty column header at index " + (c + 1));
                                    if (!unique.add(h)) throw new IllegalArgumentException("Duplicate XLSX column header: " + h);
                                    headers.add(h);
                                }
                                sinkRef[0] = request.getContext().openRecordSink(request.getTaskId(), headers);
                            } else if (sinkRef[0] != null) {
                                Map<String, String> record = new LinkedHashMap<>(headers.size() * 2);
                                boolean nonEmpty = false;
                                for (int c = 0; c < headers.size(); c++) {
                                    String v = Objects.toString(rowCells.get(c), "");
                                    if (!v.isEmpty()) nonEmpty = true;
                                    record.put(headers.get(c), v);
                                }
                                if (nonEmpty) {
                                    try {
                                        sinkRef[0].write(record);
                                    } catch (IOException e) {
                                        throw new UncheckedIOException(e);
                                    }
                                }
                            }
                        }
                    }
                });
            } catch (UncheckedIOException e) {
                throw e.getCause();
            }

            if (headers.isEmpty()) {
                throw new IllegalArgumentException("XLSX worksheet '" + targetSheet.name + "' does not contain header row " + headerRow);
            }
            TaskExecutionContext.RecordSink sink = sinkRef[0];
            long count = sink.getRowCount();
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("inputRows", TaskOutput.countMetric(count));
            metrics.put("outputRows", TaskOutput.countMetric(count));
            metrics.put("sheetName", targetSheet.name);
            metrics.put("availableSheets", sheets.stream().map(s -> s.name).toList());
            return sink.finish(
                    List.of(),
                    metrics,
                    null,
                    "Read " + count + " records from sheet '" + targetSheet.name + "' of " + request.getContext().getInputFileName()
            );
        }
    }

    private static void validateWorkbookSignature(Path file) throws IOException {
        byte[] header = new byte[4];
        try (InputStream in = Files.newInputStream(file)) {
            int read = in.read(header);
            if (read >= 2 && header[0] == 'M' && header[1] == 'Z') {
                throw new IllegalArgumentException("Executable files (.exe/.dll) are not valid workbooks and are rejected");
            }
            if (read < 4 || header[0] != 'P' || header[1] != 'K') {
                throw new IllegalArgumentException("Uploaded file is not a valid .xlsx OOXML archive");
            }
        }
    }

    private record SheetRef(String name, String relId, String targetPath) {}

    private static List<SheetRef> readSheets(ZipFile zip) throws Exception {
        Map<String, String> relTargets = new HashMap<>();
        ZipEntry relsEntry = zip.getEntry("xl/_rels/workbook.xml.rels");
        if (relsEntry != null) {
            try (InputStream in = boundedStream(zip, relsEntry)) {
                secureSaxParser().parse(in, new DefaultHandler() {
                    @Override public void startElement(String uri, String localName, String qName, Attributes attrs) {
                        if ("Relationship".equals(localName(qName))) {
                            String id = attrs.getValue("Id");
                            String target = attrs.getValue("Target");
                            if (id != null && target != null) {
                                String normalized = target.startsWith("/") ? target.substring(1) : (target.startsWith("xl/") ? target : "xl/" + target);
                                relTargets.put(id, normalized);
                            }
                        }
                    }
                });
            }
        }

        ZipEntry wbEntry = zip.getEntry("xl/workbook.xml");
        if (wbEntry == null) throw new IllegalArgumentException("Invalid .xlsx file: missing xl/workbook.xml");
        List<SheetRef> sheets = new ArrayList<>();
        try (InputStream in = boundedStream(zip, wbEntry)) {
            secureSaxParser().parse(in, new DefaultHandler() {
                @Override public void startElement(String uri, String localName, String qName, Attributes attrs) {
                    if ("sheet".equals(localName(qName))) {
                        String name = attrs.getValue("name");
                        String rId = attrs.getValue("r:id");
                        if (rId == null) {
                            for (int i = 0; i < attrs.getLength(); i++) {
                                if (attrs.getLocalName(i).equals("id") || attrs.getQName(i).endsWith(":id")) {
                                    rId = attrs.getValue(i);
                                    break;
                                }
                            }
                        }
                        String target = relTargets.getOrDefault(rId, "xl/worksheets/sheet" + (sheets.size() + 1) + ".xml");
                        sheets.add(new SheetRef(name, rId, target));
                    }
                }
            });
        }
        return sheets;
    }

    private static SheetRef selectSheet(List<SheetRef> sheets, String requestedName, int requestedIndex) {
        if (requestedName != null) {
            return sheets.stream()
                    .filter(s -> s.name.equals(requestedName))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Worksheet '" + requestedName + "' not found. Available sheets: "
                            + sheets.stream().map(s -> s.name).toList()));
        }
        if (requestedIndex < 1 || requestedIndex > sheets.size()) {
            throw new IllegalArgumentException("Worksheet index " + requestedIndex + " out of range (1.." + sheets.size() + ")");
        }
        return sheets.get(requestedIndex - 1);
    }

    private static List<String> readSharedStrings(ZipFile zip) throws Exception {
        ZipEntry sstEntry = zip.getEntry("xl/sharedStrings.xml");
        if (sstEntry == null) return List.of();
        List<String> strings = new ArrayList<>();
        try (InputStream in = boundedStream(zip, sstEntry)) {
            secureSaxParser().parse(in, new DefaultHandler() {
                private boolean inSi = false;
                private boolean inT = false;
                private final StringBuilder current = new StringBuilder();

                @Override public void startElement(String uri, String localName, String qName, Attributes attrs) {
                    String name = localName(qName);
                    if ("si".equals(name)) { inSi = true; current.setLength(0); }
                    else if ("t".equals(name) && inSi) { inT = true; }
                }

                @Override public void characters(char[] ch, int start, int length) {
                    if (inT) current.append(ch, start, length);
                }

                @Override public void endElement(String uri, String localName, String qName) {
                    String name = localName(qName);
                    if ("t".equals(name)) inT = false;
                    else if ("si".equals(name)) { inSi = false; strings.add(current.toString()); }
                }
            });
        }
        return strings;
    }

    private static String resolveCellValue(String type, String raw, List<String> sharedStrings) {
        if ("s".equals(type)) {
            int idx = Integer.parseInt(raw.trim());
            return (idx >= 0 && idx < sharedStrings.size()) ? sharedStrings.get(idx) : "";
        }
        if ("b".equals(type)) {
            return "1".equals(raw.trim()) ? "true" : "false";
        }
        return raw;
    }

    private static int parseColumnIndex(String cellRef) {
        int col = 0;
        for (int i = 0; i < cellRef.length(); i++) {
            char c = cellRef.charAt(i);
            if (Character.isLetter(c)) {
                col = col * 26 + (Character.toUpperCase(c) - 'A' + 1);
            } else {
                break;
            }
        }
        return col - 1;
    }

    private static String localName(String qName) {
        int colon = qName.indexOf(':');
        return colon >= 0 ? qName.substring(colon + 1) : qName;
    }

    private static SAXParser secureSaxParser() throws Exception {
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setXIncludeAware(false);
        return factory.newSAXParser();
    }

    private static InputStream boundedStream(ZipFile zip, ZipEntry entry) throws IOException {
        if (entry.getSize() > MAX_XML_ENTRY_BYTES) {
            throw new IllegalArgumentException("Workbook entry '" + entry.getName() + "' exceeds maximum uncompressed size limit");
        }
        InputStream raw = zip.getInputStream(entry);
        return new InputStream() {
            private long readTotal = 0;
            @Override public int read() throws IOException {
                int b = raw.read();
                if (b != -1 && ++readTotal > MAX_XML_ENTRY_BYTES) throw new IllegalArgumentException("Workbook XML exceeds decompression limit");
                return b;
            }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                int n = raw.read(b, off, len);
                if (n > 0) {
                    readTotal += n;
                    if (readTotal > MAX_XML_ENTRY_BYTES) throw new IllegalArgumentException("Workbook XML exceeds decompression limit");
                }
                return n;
            }
            @Override public void close() throws IOException { raw.close(); }
        };
    }
}
