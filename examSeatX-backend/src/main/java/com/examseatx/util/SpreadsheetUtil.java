package com.examseatx.util;

import com.opencsv.CSVReader;
import org.apache.poi.ss.usermodel.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared Excel (.xlsx/.xls) and CSV parsing helpers for bulk uploads.
 */
public final class SpreadsheetUtil {

    private SpreadsheetUtil() {}

    public static class SheetTable {
        private final String sheetName;
        private final List<String[]> rows;

        public SheetTable(String sheetName, List<String[]> rows) {
            this.sheetName = sheetName;
            this.rows = rows;
        }

        public String getSheetName() { return sheetName; }
        public List<String[]> getRows() { return rows; }
    }

    public static boolean isExcelFile(MultipartFile file) {
        String name = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";
        return name.endsWith(".xlsx") || name.endsWith(".xls");
    }

    public static List<SheetTable> readTables(MultipartFile file) throws Exception {
        return isExcelFile(file)
                ? parseExcelSheets(file)
                : List.of(new SheetTable("CSV", parseCsvRows(file)));
    }

    public static List<SheetTable> parseExcelSheets(MultipartFile file) throws Exception {
        List<SheetTable> tables = new ArrayList<>();
        try (Workbook workbook = WorkbookFactory.create(file.getInputStream())) {
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            DataFormatter formatter = new DataFormatter();

            for (int s = 0; s < workbook.getNumberOfSheets(); s++) {
                Sheet sheet = workbook.getSheetAt(s);
                if (sheet == null) continue;

                List<String[]> sheetRows = new ArrayList<>();
                for (Row row : sheet) {
                    if (row == null) continue;
                    int lastCol = Math.max(row.getLastCellNum(), 10);
                    String[] tokens = new String[lastCol];
                    boolean hasData = false;
                    for (int cn = 0; cn < lastCol; cn++) {
                        Cell cell = row.getCell(cn, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
                        tokens[cn] = extractCellText(cell, formatter, evaluator);
                        if (!tokens[cn].isEmpty()) hasData = true;
                    }
                    if (hasData) {
                        sheetRows.add(tokens);
                    }
                }
                if (!sheetRows.isEmpty()) {
                    tables.add(new SheetTable(sheet.getSheetName(), sheetRows));
                }
            }
        }
        return tables;
    }

    public static List<String[]> parseCsvRows(MultipartFile file) throws Exception {
        List<String[]> rows = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String rawLine;
            int lineNumber = 0;
            while ((rawLine = reader.readLine()) != null) {
                lineNumber++;
                String line = rawLine.trim();
                if (lineNumber == 1 && line.startsWith("\uFEFF")) {
                    line = line.substring(1).trim();
                }
                if (line.isEmpty() || line.startsWith("#")) continue;

                if (line.contains(",") && line.contains("\"")) {
                    try (CSVReader csvReader = new CSVReader(new StringReader(line))) {
                        String[] parsed = csvReader.readNext();
                        if (parsed != null) {
                            for (int i = 0; i < parsed.length; i++) {
                                parsed[i] = parsed[i].trim();
                            }
                            rows.add(parsed);
                            continue;
                        }
                    } catch (Exception ignored) {}
                }

                String delimiter = line.contains(",") ? "," : (line.contains(";") ? ";" : "\t");
                String[] tokens = line.split(delimiter, -1);
                for (int i = 0; i < tokens.length; i++) {
                    tokens[i] = tokens[i].trim().replace("\"", "");
                }
                rows.add(tokens);
            }
        }
        return rows;
    }

    public static String extractCellText(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null) return "";
        try {
            CellType type = cell.getCellType();
            if (type == CellType.FORMULA) {
                CellValue evaluated = evaluator.evaluate(cell);
                if (evaluated == null) return "";
                return switch (evaluated.getCellType()) {
                    case STRING -> evaluated.getStringValue().trim();
                    case NUMERIC -> formatNumericValue(evaluated.getNumberValue(), cell, formatter, evaluator);
                    case BOOLEAN -> String.valueOf(evaluated.getBooleanValue());
                    default -> "";
                };
            }
            if (type == CellType.NUMERIC && !DateUtil.isCellDateFormatted(cell)) {
                return formatNumericValue(cell.getNumericCellValue(), cell, formatter, evaluator);
            }
            return formatter.formatCellValue(cell, evaluator).trim();
        } catch (Exception e) {
            return formatter.formatCellValue(cell).trim();
        }
    }

    public static String formatNumericValue(double val, Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (val == Math.rint(val) && !Double.isInfinite(val)) {
            return BigDecimal.valueOf(val).stripTrailingZeros().toPlainString();
        }
        String formatted = formatter.formatCellValue(cell, evaluator).trim();
        return formatted.isEmpty() ? BigDecimal.valueOf(val).stripTrailingZeros().toPlainString() : formatted;
    }

    public static boolean isNotesSheetName(String name) {
        if (name == null) return false;
        String lower = name.trim().toLowerCase();
        return lower.contains("note")
                || lower.contains("readme")
                || lower.contains("info")
                || lower.contains("summary")
                || lower.contains("instruction")
                || lower.contains("overview")
                || lower.contains("placeholder");
    }

    public static boolean isSerialHeader(String normalizedHeader) {
        return normalizedHeader.equals("slno")
                || normalizedHeader.equals("sl")
                || normalizedHeader.equals("sno")
                || normalizedHeader.equals("srno")
                || normalizedHeader.equals("serialno")
                || normalizedHeader.equals("serial");
    }

    public static int inferFirstNonEmptyColumn(List<String[]> dataRows) {
        for (String[] row : dataRows) {
            for (int i = 0; i < row.length; i++) {
                if (!row[i].isBlank()) return i;
            }
        }
        return 0;
    }

    public static Integer parseIntSafe(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String digits = raw.replaceAll("[^0-9-]", "");
        if (digits.isEmpty() || digits.equals("-")) return null;
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
