package com.examseatx.controller;

import com.examseatx.model.Student;
import com.examseatx.repository.StudentRepository;
import com.opencsv.CSVReader;
import org.apache.poi.ss.usermodel.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/api/students")
@CrossOrigin(origins = "*")
public class StudentController {

    private static final Logger log = LoggerFactory.getLogger(StudentController.class);
    private final StudentRepository studentRepository;

    public StudentController(StudentRepository studentRepository) {
        this.studentRepository = studentRepository;
    }

    @GetMapping
    public List<Student> getAllStudents() {
        return studentRepository.findAll();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Student> getStudent(@PathVariable Long id) {
        return studentRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/roll/{rollNumber}")
    public ResponseEntity<Student> getByRoll(@PathVariable String rollNumber) {
        return studentRepository.findByRollNumber(rollNumber)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/count")
    public Map<String, Long> count() {
        return Map.of("count", studentRepository.count());
    }

    @PostMapping
    public ResponseEntity<?> createStudent(@RequestBody Student student) {
        if (student.getRollNumber() != null) {
            student.setRollNumber(student.getRollNumber().trim().toUpperCase());
            if (studentRepository.existsByRollNumber(student.getRollNumber())) {
                return ResponseEntity.badRequest().body(Map.of("message", "Register No '" + student.getRollNumber() + "' already exists."));
            }
        }
        if (student.getEmail() != null && student.getEmail().isBlank()) {
            student.setEmail(null);
        }
        return ResponseEntity.ok(studentRepository.save(student));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Student> updateStudent(@PathVariable Long id, @RequestBody Student updated) {
        return studentRepository.findById(id).map(existing -> {
            existing.setFirstName(updated.getFirstName());
            existing.setLastName(updated.getLastName());
            existing.setEmail(updated.getEmail());
            existing.setDepartment(updated.getDepartment());
            existing.setSemester(updated.getSemester());
            existing.setBranchCode(updated.getBranchCode());
            existing.setExamType(updated.getExamType());
            existing.setAcademicYear(updated.getAcademicYear());
            existing.setProgram(updated.getProgram());
            existing.setSubjectCode(updated.getSubjectCode());
            existing.setSubjectName(updated.getSubjectName());
            existing.setActive(updated.isActive());
            return ResponseEntity.ok(studentRepository.save(existing));
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteStudent(@PathVariable Long id) {
        studentRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    private static class SheetTable {
        final String sheetName;
        final List<String[]> rows;

        SheetTable(String sheetName, List<String[]> rows) {
            this.sheetName = sheetName;
            this.rows = rows;
        }
    }

    private static class HeaderMapping {
        boolean hasHeader = false;
        int headerRowIndex = -1;
        int matchScore = 0;
        int rollCol = 0;
        int serialCol = -1;
        int nameCol = -1;
        int emailCol = -1;
        int deptCol = -1;
        int semCol = -1;
        int branchCol = -1;
        int examTypeCol = -1;
        int acadCol = -1;
        int progCol = -1;
        int subjCodeCol = -1;
        int subjNameCol = -1;
    }

    /**
     * Resilient Student Bulk Upload.
     * Supports multi-sheet Excel (.xlsx, .xls) and CSV (.csv) workbooks.
     * Automatically skips README/Notes/Placeholder sheets and processes all valid student worksheets.
     */
    @PostMapping(value = "/upload-csv", consumes = {"multipart/form-data"})
    public ResponseEntity<Map<String, Object>> uploadStudentsCsv(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "The uploaded file is empty. Please select a valid Excel (.xlsx/.xls) or .csv file."
            ));
        }

        List<Student> studentsToSave = new ArrayList<>();
        List<String> processedSheets = new ArrayList<>();
        int skippedDuplicates = 0;
        String originalFilename = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase() : "";

        try {
            List<SheetTable> tables = (originalFilename.endsWith(".xlsx") || originalFilename.endsWith(".xls"))
                    ? parseExcelSheets(file)
                    : List.of(new SheetTable("CSV", parseCsvRows(file)));

            if (tables.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "No rows found in the uploaded file. Please check that the spreadsheet is not empty."
                ));
            }

            // Detect headers per sheet first; if multiple sheets exist, prefer sheets with detected headers
            List<HeaderMapping> mappings = new ArrayList<>(tables.size());
            boolean anySheetHasHeader = false;
            for (SheetTable table : tables) {
                HeaderMapping m = detectHeaderMapping(table.rows);
                mappings.add(m);
                if (m.hasHeader) anySheetHasHeader = true;
            }

            Set<String> existingRolls = new HashSet<>(studentRepository.findAllRollNumbersUpper());
            Set<String> existingEmails = new HashSet<>(studentRepository.findAllEmailsLower());
            Set<String> seenRollsInFile = new HashSet<>();

            for (int t = 0; t < tables.size(); t++) {
                SheetTable table = tables.get(t);
                HeaderMapping mapping = mappings.get(t);

                // In multi-sheet workbooks, skip notes/README/placeholder sheets that lack table headers
                if (tables.size() > 1 && !mapping.hasHeader) {
                    log.info("Skipping non-table / notes sheet: {}", table.sheetName);
                    continue;
                }
                if (isNotesSheetName(table.sheetName) && !mapping.hasHeader) {
                    continue;
                }

                int startIndex = mapping.hasHeader ? mapping.headerRowIndex + 1 : 0;
                if (!mapping.hasHeader) {
                    mapping.rollCol = inferFirstNonEmptyColumn(table.rows);
                }

                int savedFromSheet = 0;

                for (int r = startIndex; r < table.rows.size(); r++) {
                    String[] tokens = table.rows.get(r);
                    if (tokens.length == 0) continue;

                    String roll = (mapping.rollCol >= 0 && mapping.rollCol < tokens.length)
                            ? tokens[mapping.rollCol].trim().toUpperCase()
                            : "";
                    if (roll.isEmpty() || isSkippableOrProse(roll)) continue;

                    if (!seenRollsInFile.add(roll) || existingRolls.contains(roll)) {
                        skippedDuplicates++;
                        continue;
                    }

                    String firstName = "";
                    String lastName = "";
                    String email = null;
                    String department = null;
                    Integer semester = 5;
                    String branchCode = null;
                    String examType = "Regular";
                    String academicYear = "2024-25";
                    String program = "B.Tech";
                    String subjectCode = null;
                    String subjectName = null;

                    if (mapping.hasHeader) {
                        if (mapping.nameCol >= 0 && mapping.nameCol < tokens.length && !tokens[mapping.nameCol].isBlank()) {
                            String[] nameParts = tokens[mapping.nameCol].trim().split("\\s+", 2);
                            firstName = nameParts[0];
                            if (nameParts.length > 1) lastName = nameParts[1];
                        }
                        if (mapping.emailCol >= 0 && mapping.emailCol < tokens.length && tokens[mapping.emailCol].contains("@")) {
                            email = tokens[mapping.emailCol].trim();
                        }
                        if (mapping.deptCol >= 0 && mapping.deptCol < tokens.length && !tokens[mapping.deptCol].isBlank()) {
                            department = tokens[mapping.deptCol].trim();
                        }
                        if (mapping.branchCol >= 0 && mapping.branchCol < tokens.length && !tokens[mapping.branchCol].isBlank()) {
                            branchCode = tokens[mapping.branchCol].trim().toUpperCase();
                        }
                        if (mapping.semCol >= 0 && mapping.semCol < tokens.length && !tokens[mapping.semCol].isBlank()) {
                            Integer parsedSem = parseSemester(tokens[mapping.semCol]);
                            if (parsedSem != null) semester = parsedSem;
                        }
                        if (mapping.examTypeCol >= 0 && mapping.examTypeCol < tokens.length && !tokens[mapping.examTypeCol].isBlank()) {
                            examType = tokens[mapping.examTypeCol].trim();
                        }
                        if (mapping.acadCol >= 0 && mapping.acadCol < tokens.length && !tokens[mapping.acadCol].isBlank()) {
                            academicYear = tokens[mapping.acadCol].trim();
                        }
                        if (mapping.progCol >= 0 && mapping.progCol < tokens.length && !tokens[mapping.progCol].isBlank()) {
                            program = tokens[mapping.progCol].trim();
                        }
                        if (mapping.subjCodeCol >= 0 && mapping.subjCodeCol < tokens.length && !tokens[mapping.subjCodeCol].isBlank()) {
                            subjectCode = tokens[mapping.subjCodeCol].trim();
                        }
                        if (mapping.subjNameCol >= 0 && mapping.subjNameCol < tokens.length && !tokens[mapping.subjNameCol].isBlank()) {
                            subjectName = tokens[mapping.subjNameCol].trim();
                        }
                    } else {
                        int base = mapping.rollCol;
                        Integer secondAsSem = (base + 1 < tokens.length) ? parseSemester(tokens[base + 1]) : null;
                        if (base + 3 < tokens.length && secondAsSem != null) {
                            semester = secondAsSem;
                            if (!tokens[base + 2].isBlank()) branchCode = tokens[base + 2].trim().toUpperCase();
                            if (!tokens[base + 3].isBlank()) department = tokens[base + 3].trim();
                            if (base + 4 < tokens.length && !tokens[base + 4].isBlank()) examType = tokens[base + 4].trim();
                        } else {
                            if (base + 1 < tokens.length && !tokens[base + 1].isBlank()) {
                                String[] nameParts = tokens[base + 1].trim().split("\\s+", 2);
                                firstName = nameParts[0];
                                if (nameParts.length > 1) lastName = nameParts[1];
                            }
                            if (base + 2 < tokens.length && !tokens[base + 2].isBlank()) {
                                if (tokens[base + 2].contains("@")) {
                                    email = tokens[base + 2];
                                } else if (lastName.isEmpty()) {
                                    lastName = tokens[base + 2];
                                } else {
                                    department = tokens[base + 2];
                                }
                            }
                            if (base + 3 < tokens.length && !tokens[base + 3].isBlank()) {
                                if (tokens[base + 3].contains("@")) {
                                    email = tokens[base + 3];
                                } else {
                                    department = tokens[base + 3];
                                }
                            }
                            if (base + 4 < tokens.length && !tokens[base + 4].isBlank()) {
                                department = tokens[base + 4];
                            }
                            if (base + 5 < tokens.length && !tokens[base + 5].isBlank()) {
                                Integer parsedSem = parseSemester(tokens[base + 5]);
                                if (parsedSem != null) semester = parsedSem;
                            }
                            if (base + 6 < tokens.length && !tokens[base + 6].isBlank()) {
                                academicYear = tokens[base + 6];
                            }
                            if (base + 7 < tokens.length && !tokens[base + 7].isBlank()) {
                                program = tokens[base + 7];
                            }
                            if (base + 8 < tokens.length && !tokens[base + 8].isBlank()) {
                                subjectCode = tokens[base + 8].trim();
                            }
                            if (base + 9 < tokens.length && !tokens[base + 9].isBlank()) {
                                subjectName = tokens[base + 9].trim();
                            }
                        }
                    }

                    if (department == null || department.isBlank()) {
                        department = (branchCode != null && !branchCode.isBlank()) ? branchCode : "General";
                    }

                    if (subjectCode != null && subjectName == null) {
                        subjectName = subjectCode;
                    } else if (subjectName != null && subjectCode == null) {
                        subjectCode = subjectName;
                    }

                    if (email != null) {
                        String lowerEmail = email.toLowerCase();
                        if (email.isBlank() || !existingEmails.add(lowerEmail)) {
                            email = null;
                        }
                    }

                    studentsToSave.add(Student.builder()
                            .rollNumber(roll)
                            .firstName(firstName)
                            .lastName(lastName)
                            .email(email)
                            .department(department)
                            .semester(semester)
                            .branchCode(branchCode)
                            .examType(examType)
                            .academicYear(academicYear)
                            .program(program)
                            .subjectCode(subjectCode)
                            .subjectName(subjectName)
                            .active(true)
                            .build());
                    savedFromSheet++;
                }

                if (savedFromSheet > 0) {
                    processedSheets.add(table.sheetName);
                }
            }

            if (studentsToSave.isEmpty() && skippedDuplicates == 0) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", anySheetHasHeader
                                ? "No valid student rows found under the detected headers."
                                : "No student table headers found. Ensure sheets contain Register No, Semester, Branch Code, Department, and Exam Type columns."
                ));
            }

            if (!studentsToSave.isEmpty()) {
                studentRepository.saveAll(studentsToSave);
            }

            log.info("Uploaded roster processed: {} saved from sheets {}, {} skipped duplicates.",
                    studentsToSave.size(), processedSheets, skippedDuplicates);

            String sheetsInfo = processedSheets.isEmpty() ? "" : " from [" + String.join(", ", processedSheets) + "]";
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "importedCount", studentsToSave.size(),
                    "skippedDuplicates", skippedDuplicates,
                    "sheetsProcessed", processedSheets,
                    "message", String.format("Successfully imported %d students%s (%d duplicate/existing register numbers skipped).",
                            studentsToSave.size(), sheetsInfo, skippedDuplicates)
            ));

        } catch (Exception e) {
            log.error("Student roster upload processing failed", e);
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Failed to parse file: " + e.getMessage()
            ));
        }
    }

    private List<SheetTable> parseExcelSheets(MultipartFile file) throws Exception {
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

    private String extractCellText(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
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

    private String formatNumericValue(double val, Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (val == Math.rint(val) && !Double.isInfinite(val)) {
            return BigDecimal.valueOf(val).stripTrailingZeros().toPlainString();
        }
        String formatted = formatter.formatCellValue(cell, evaluator).trim();
        return formatted.isEmpty() ? BigDecimal.valueOf(val).stripTrailingZeros().toPlainString() : formatted;
    }

    private List<String[]> parseCsvRows(MultipartFile file) throws Exception {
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

    private HeaderMapping detectHeaderMapping(List<String[]> dataRows) {
        HeaderMapping best = new HeaderMapping();
        int maxScan = Math.min(15, dataRows.size());

        for (int rowIdx = 0; rowIdx < maxScan; rowIdx++) {
            String[] row = dataRows.get(rowIdx);
            HeaderMapping candidate = new HeaderMapping();
            candidate.headerRowIndex = rowIdx;
            boolean matchedRoll = false;

            for (int i = 0; i < row.length; i++) {
                String raw = row[i].trim();
                // Ignore prose/long sentences when detecting table headers
                if (raw.length() > 40) continue;

                String h = raw.toLowerCase().replaceAll("[^a-z0-9]", "");
                if (h.isEmpty()) continue;

                if (h.equals("slno") || h.equals("sl") || h.equals("sno") || h.equals("srno") || h.equals("serialno") || h.equals("serial")) {
                    candidate.serialCol = i;
                } else if (isRegisterHeader(h)) {
                    candidate.rollCol = i;
                    matchedRoll = true;
                    candidate.matchScore += 2;
                } else if (h.equals("name") || h.contains("studentname") || h.contains("candidatename") || h.equals("fullname") || h.equals("firstname")) {
                    candidate.nameCol = i;
                    candidate.matchScore++;
                } else if (h.contains("mail")) {
                    candidate.emailCol = i;
                    candidate.matchScore++;
                } else if (h.equals("branchcode") || h.equals("bcode") || h.equals("deptcode") || h.equals("branch")) {
                    candidate.branchCol = i;
                    candidate.matchScore++;
                } else if (h.contains("dept") || h.contains("department") || h.equals("branchname")) {
                    candidate.deptCol = i;
                    candidate.matchScore++;
                } else if (h.equals("sem") || h.contains("semester") || h.equals("semno")) {
                    candidate.semCol = i;
                    candidate.matchScore++;
                } else if (h.contains("examtype") || h.equals("type") || h.contains("category") || h.contains("appearance") || h.contains("regularsupply")) {
                    candidate.examTypeCol = i;
                    candidate.matchScore++;
                } else if (h.contains("year") || h.contains("batch")) {
                    candidate.acadCol = i;
                    candidate.matchScore++;
                } else if (h.contains("program") || h.equals("prog") || h.equals("degree")) {
                    candidate.progCol = i;
                    candidate.matchScore++;
                } else if (h.contains("subcode") || h.contains("subjectcode") || h.contains("coursecode") || h.contains("papercode")) {
                    candidate.subjCodeCol = i;
                    candidate.matchScore++;
                } else if (h.contains("subject") || h.contains("course") || h.contains("elective") || h.contains("paper")) {
                    candidate.subjNameCol = i;
                    candidate.matchScore++;
                }
            }

            boolean validHeader = candidate.matchScore >= 2 || (matchedRoll && rowIdx == 0);
            if (validHeader && candidate.matchScore > best.matchScore) {
                candidate.hasHeader = true;
                best = candidate;
            }
        }

        if (best.hasHeader && best.rollCol == 0 && best.serialCol == 0) {
            best.rollCol = 1;
        }
        return best;
    }

    private boolean isNotesSheetName(String name) {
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

    private boolean isRegisterHeader(String h) {
        if (h.contains("regular")) return false;
        return h.contains("roll")
                || h.contains("register")
                || h.equals("regno")
                || h.equals("regnum")
                || h.equals("reg")
                || h.startsWith("regno")
                || h.equals("usn")
                || h.equals("htno")
                || h.contains("hallticket")
                || h.contains("studentid")
                || h.contains("candidateid")
                || h.contains("enroll");
    }

    private int inferFirstNonEmptyColumn(List<String[]> dataRows) {
        for (String[] row : dataRows) {
            for (int i = 0; i < row.length; i++) {
                if (!row[i].isBlank()) return i;
            }
        }
        return 0;
    }

    private boolean isSkippableOrProse(String roll) {
        // Reject prose sentences (like README notes) or repeated headers/footers
        if (roll.length() > 35 || roll.split("\\s+").length > 3 || roll.endsWith(".")) {
            return true;
        }
        String lower = roll.toLowerCase().replaceAll("[^a-z0-9]", "");
        return lower.equals("roll")
                || lower.equals("rollno")
                || lower.equals("rollnumber")
                || lower.equals("registerno")
                || lower.equals("registernumber")
                || lower.equals("regno")
                || lower.equals("studentid")
                || lower.equals("id")
                || lower.startsWith("total")
                || lower.startsWith("note")
                || lower.startsWith("signature");
    }

    private Integer parseSemester(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String digits = raw.replaceAll("[^0-9]", "");
        if (!digits.isEmpty()) {
            try {
                int val = Integer.parseInt(digits);
                if (val >= 1 && val <= 12) return val;
            } catch (NumberFormatException ignored) {}
        }
        return switch (raw.trim().toUpperCase()) {
            case "I" -> 1;
            case "II" -> 2;
            case "III" -> 3;
            case "IV" -> 4;
            case "V" -> 5;
            case "VI" -> 6;
            case "VII" -> 7;
            case "VIII" -> 8;
            default -> null;
        };
    }
}
