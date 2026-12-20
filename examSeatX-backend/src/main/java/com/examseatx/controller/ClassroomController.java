package com.examseatx.controller;

import com.examseatx.model.Classroom;
import com.examseatx.repository.ClassroomRepository;
import com.examseatx.util.SpreadsheetUtil;
import com.examseatx.util.SpreadsheetUtil.SheetTable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

@RestController
@RequestMapping("/api/classrooms")
@CrossOrigin(origins = "*")
public class ClassroomController {

    private static final Logger log = LoggerFactory.getLogger(ClassroomController.class);
    private final ClassroomRepository classroomRepository;

    public ClassroomController(ClassroomRepository classroomRepository) {
        this.classroomRepository = classroomRepository;
    }

    @GetMapping
    public List<Classroom> getAll() {
        return classroomRepository.findAll();
    }

    @GetMapping("/{id}")
    public ResponseEntity<Classroom> getOne(@PathVariable Long id) {
        return classroomRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping("/count")
    public Map<String, Long> count() {
        return Map.of("count", classroomRepository.count());
    }

    @PostMapping
    public Classroom create(@RequestBody Classroom classroom) {
        normalizeBenchLayout(classroom);
        return classroomRepository.save(classroom);
    }

    @PutMapping("/{id}")
    public ResponseEntity<Classroom> update(@PathVariable Long id, @RequestBody Classroom updated) {
        return classroomRepository.findById(id).map(existing -> {
            existing.setRoomNumber(updated.getRoomNumber());
            existing.setBuilding(updated.getBuilding());
            existing.setFloor(updated.getFloor());
            existing.setBenches(updated.getBenches());
            existing.setRows(updated.getRows());
            existing.setColumns(updated.getColumns());
            existing.setCapacity(updated.getCapacity());
            normalizeBenchLayout(existing);
            existing.setAvailable(updated.isAvailable());
            existing.setNotes(updated.getNotes());
            return ResponseEntity.ok(classroomRepository.save(existing));
        }).orElse(ResponseEntity.notFound().build());
    }

    @PatchMapping("/{id}/toggle-availability")
    public ResponseEntity<Classroom> toggleAvailability(@PathVariable Long id) {
        return classroomRepository.findById(id).map(existing -> {
            existing.setAvailable(!existing.isAvailable());
            return ResponseEntity.ok(classroomRepository.save(existing));
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        classroomRepository.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    private static class ClassroomHeaderMapping {
        boolean hasHeader = false;
        int headerRowIndex = -1;
        int matchScore = 0;
        int roomCol = 0;
        int serialCol = -1;
        int buildingCol = -1;
        int floorCol = -1;
        int benchesCol = -1;
        int benchColsCol = -1;
        int rowsCol = -1;
        int colsCol = -1;
        int capacityCol = -1;
        int notesCol = -1;
    }

    /**
     * Bulk upload classrooms from Excel (.xlsx/.xls) or CSV (.csv).
     * Supports bench-based sheets (roomNumber, building, floor, benches, notes)
     * as well as seat-capacity or rows x columns sheets.
     */
    @PostMapping(value = "/upload", consumes = {"multipart/form-data"})
    public ResponseEntity<Map<String, Object>> uploadClassrooms(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "The uploaded file is empty. Please select a valid Excel (.xlsx/.xls) or .csv file."
            ));
        }

        List<Classroom> classroomsToSave = new ArrayList<>();
        List<String> processedSheets = new ArrayList<>();
        int skippedDuplicates = 0;

        try {
            List<SheetTable> tables = SpreadsheetUtil.readTables(file);
            if (tables.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", "No rows found in the uploaded file."
                ));
            }

            List<ClassroomHeaderMapping> mappings = new ArrayList<>(tables.size());
            boolean anyHeader = false;
            for (SheetTable table : tables) {
                ClassroomHeaderMapping m = detectHeaderMapping(table.getRows());
                mappings.add(m);
                if (m.hasHeader) anyHeader = true;
            }

            Set<String> existingRooms = new HashSet<>(classroomRepository.findAllRoomNumbersUpper());
            Set<String> seenRoomsInFile = new HashSet<>();

            for (int t = 0; t < tables.size(); t++) {
                SheetTable table = tables.get(t);
                ClassroomHeaderMapping mapping = mappings.get(t);

                if (tables.size() > 1 && !mapping.hasHeader) continue;
                if (SpreadsheetUtil.isNotesSheetName(table.getSheetName()) && !mapping.hasHeader) continue;

                int startIndex = mapping.hasHeader ? mapping.headerRowIndex + 1 : 0;
                if (!mapping.hasHeader) {
                    mapping.roomCol = SpreadsheetUtil.inferFirstNonEmptyColumn(table.getRows());
                }

                int savedFromSheet = 0;

                for (int r = startIndex; r < table.getRows().size(); r++) {
                    String[] tokens = table.getRows().get(r);
                    if (tokens.length == 0) continue;

                    String room = (mapping.roomCol >= 0 && mapping.roomCol < tokens.length)
                            ? tokens[mapping.roomCol].trim()
                            : "";
                    if (room.isEmpty() || isSkippableRow(room)) continue;

                    String roomKey = room.toUpperCase();
                    if (!seenRoomsInFile.add(roomKey) || existingRooms.contains(roomKey)) {
                        skippedDuplicates++;
                        continue;
                    }

                    String building = "Main Block";
                    Integer floor = 0;
                    Integer benches = null;
                    Integer benchColumns = 2;
                    Integer rows = null;
                    Integer columns = null;
                    Integer capacity = null;
                    String notes = null;

                    if (mapping.hasHeader) {
                        if (mapping.buildingCol >= 0 && mapping.buildingCol < tokens.length && !tokens[mapping.buildingCol].isBlank()) {
                            building = tokens[mapping.buildingCol].trim();
                        }
                        if (mapping.floorCol >= 0 && mapping.floorCol < tokens.length && !tokens[mapping.floorCol].isBlank()) {
                            Integer f = SpreadsheetUtil.parseIntSafe(tokens[mapping.floorCol]);
                            if (f != null) floor = f;
                        }
                        if (mapping.benchesCol >= 0 && mapping.benchesCol < tokens.length && !tokens[mapping.benchesCol].isBlank()) {
                            benches = SpreadsheetUtil.parseIntSafe(tokens[mapping.benchesCol]);
                        }
                        if (mapping.benchColsCol >= 0 && mapping.benchColsCol < tokens.length && !tokens[mapping.benchColsCol].isBlank()) {
                            Integer bc = SpreadsheetUtil.parseIntSafe(tokens[mapping.benchColsCol]);
                            if (bc != null && bc > 0) benchColumns = bc;
                        }
                        if (mapping.rowsCol >= 0 && mapping.rowsCol < tokens.length && !tokens[mapping.rowsCol].isBlank()) {
                            rows = SpreadsheetUtil.parseIntSafe(tokens[mapping.rowsCol]);
                        }
                        if (mapping.colsCol >= 0 && mapping.colsCol < tokens.length && !tokens[mapping.colsCol].isBlank()) {
                            columns = SpreadsheetUtil.parseIntSafe(tokens[mapping.colsCol]);
                        }
                        if (mapping.capacityCol >= 0 && mapping.capacityCol < tokens.length && !tokens[mapping.capacityCol].isBlank()) {
                            capacity = SpreadsheetUtil.parseIntSafe(tokens[mapping.capacityCol]);
                        }
                        if (mapping.notesCol >= 0 && mapping.notesCol < tokens.length && !tokens[mapping.notesCol].isBlank()) {
                            notes = tokens[mapping.notesCol].trim();
                        }
                    } else {
                        // Positional fallback: roomNumber, building, floor, benches, notes
                        int base = mapping.roomCol;
                        if (base + 1 < tokens.length && !tokens[base + 1].isBlank()) {
                            Integer maybeBenches = SpreadsheetUtil.parseIntSafe(tokens[base + 1]);
                            if (maybeBenches != null && base + 2 >= tokens.length) {
                                benches = maybeBenches;
                            } else if (maybeBenches != null && tokens.length <= base + 2) {
                                benches = maybeBenches;
                            } else {
                                building = tokens[base + 1].trim();
                            }
                        }
                        if (base + 2 < tokens.length && !tokens[base + 2].isBlank()) {
                            Integer val = SpreadsheetUtil.parseIntSafe(tokens[base + 2]);
                            if (val != null) {
                                if (base + 3 < tokens.length && !tokens[base + 3].isBlank()) {
                                    floor = val;
                                } else if (benches == null) {
                                    benches = val;
                                }
                            }
                        }
                        if (base + 3 < tokens.length && !tokens[base + 3].isBlank()) {
                            benches = SpreadsheetUtil.parseIntSafe(tokens[base + 3]);
                        }
                        if (base + 4 < tokens.length && !tokens[base + 4].isBlank()) {
                            notes = tokens[base + 4].trim();
                        }
                    }

                    // If columns wasn't explicitly set, derive from benchColumns (2 seats per bench)
                    if ((columns == null || columns <= 0) && benches != null && benches > 0) {
                        columns = benchColumns * 2;
                    }

                    Classroom classroom = new Classroom();
                    classroom.setRoomNumber(room);
                    classroom.setBuilding(building);
                    classroom.setFloor(floor);
                    classroom.setBenches(benches);
                    classroom.setRows(rows);
                    classroom.setColumns(columns);
                    classroom.setCapacity(capacity);
                    classroom.setAvailable(true);
                    classroom.setNotes(notes);
                    normalizeBenchLayout(classroom);

                    if (classroom.getCapacity() == null || classroom.getCapacity() <= 0) {
                        continue;
                    }

                    classroomsToSave.add(classroom);
                    savedFromSheet++;
                }

                if (savedFromSheet > 0) {
                    processedSheets.add(table.getSheetName());
                }
            }

            if (classroomsToSave.isEmpty() && skippedDuplicates == 0) {
                return ResponseEntity.badRequest().body(Map.of(
                        "success", false,
                        "message", anyHeader
                                ? "No valid classroom rows found. Ensure Benches or Capacity is > 0."
                                : "No classroom table headers found. Include columns like Room Number, Building, Floor, Benches."
                ));
            }

            if (!classroomsToSave.isEmpty()) {
                classroomRepository.saveAll(classroomsToSave);
            }

            String sheetsInfo = processedSheets.isEmpty() ? "" : " from [" + String.join(", ", processedSheets) + "]";
            log.info("Uploaded classrooms processed: {} saved{}, {} skipped duplicates.", classroomsToSave.size(), sheetsInfo, skippedDuplicates);

            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "importedCount", classroomsToSave.size(),
                    "skippedDuplicates", skippedDuplicates,
                    "sheetsProcessed", processedSheets,
                    "message", String.format("Successfully imported %d classrooms%s (%d duplicates skipped).",
                            classroomsToSave.size(), sheetsInfo, skippedDuplicates)
            ));
        } catch (Exception e) {
            log.error("Classroom upload failed", e);
            return ResponseEntity.badRequest().body(Map.of(
                    "success", false,
                    "message", "Failed to parse file: " + e.getMessage()
            ));
        }
    }

    private void normalizeBenchLayout(Classroom classroom) {
        if (classroom.getBenches() != null && classroom.getBenches() > 0) {
            classroom.setCapacity(classroom.getBenches() * 2);
            if (classroom.getColumns() == null || classroom.getColumns() <= 0) {
                classroom.setColumns(4);
            }
            if (classroom.getRows() == null || classroom.getRows() <= 0) {
                int r = (int) Math.ceil((double) classroom.getCapacity() / classroom.getColumns());
                classroom.setRows(Math.max(r, 1));
            }
        } else if (classroom.getCapacity() != null && classroom.getCapacity() > 0) {
            classroom.setBenches((int) Math.ceil(classroom.getCapacity() / 2.0));
            if (classroom.getColumns() == null || classroom.getColumns() <= 0) {
                classroom.setColumns(4);
            }
            if (classroom.getRows() == null || classroom.getRows() <= 0) {
                int r = (int) Math.ceil((double) classroom.getCapacity() / classroom.getColumns());
                classroom.setRows(Math.max(r, 1));
            }
        } else if (classroom.getRows() != null && classroom.getRows() > 0 && classroom.getColumns() != null && classroom.getColumns() > 0) {
            classroom.setCapacity(classroom.getRows() * classroom.getColumns());
            classroom.setBenches((int) Math.ceil(classroom.getCapacity() / 2.0));
        }
    }

    private ClassroomHeaderMapping detectHeaderMapping(List<String[]> dataRows) {
        ClassroomHeaderMapping best = new ClassroomHeaderMapping();
        int maxScan = Math.min(15, dataRows.size());

        for (int rowIdx = 0; rowIdx < maxScan; rowIdx++) {
            String[] row = dataRows.get(rowIdx);
            ClassroomHeaderMapping candidate = new ClassroomHeaderMapping();
            candidate.headerRowIndex = rowIdx;
            boolean matchedRoom = false;

            for (int i = 0; i < row.length; i++) {
                String raw = row[i].trim();
                if (raw.length() > 40) continue;

                String h = raw.toLowerCase().replaceAll("[^a-z0-9]", "");
                if (h.isEmpty()) continue;

                if (SpreadsheetUtil.isSerialHeader(h)) {
                    candidate.serialCol = i;
                } else if (isRoomHeader(h)) {
                    candidate.roomCol = i;
                    matchedRoom = true;
                    candidate.matchScore += 2;
                } else if (h.contains("building") || h.contains("block") || h.equals("wing")) {
                    candidate.buildingCol = i;
                    candidate.matchScore++;
                } else if (h.contains("floor") || h.equals("level")) {
                    candidate.floorCol = i;
                    candidate.matchScore++;
                } else if (h.contains("benchcol") || h.contains("aisle")) {
                    candidate.benchColsCol = i;
                    candidate.matchScore++;
                } else if (h.contains("bench") || h.contains("desk")) {
                    candidate.benchesCol = i;
                    candidate.matchScore++;
                } else if (h.equals("rows") || h.equals("row")) {
                    candidate.rowsCol = i;
                    candidate.matchScore++;
                } else if (h.equals("columns") || h.equals("cols") || h.equals("col")) {
                    candidate.colsCol = i;
                    candidate.matchScore++;
                } else if (h.contains("capacity") || h.contains("seat")) {
                    candidate.capacityCol = i;
                    candidate.matchScore++;
                } else if (h.contains("note") || h.contains("remark")) {
                    candidate.notesCol = i;
                    candidate.matchScore++;
                }
            }

            boolean validHeader = candidate.matchScore >= 2 || (matchedRoom && rowIdx == 0);
            if (validHeader && candidate.matchScore > best.matchScore) {
                candidate.hasHeader = true;
                best = candidate;
            }
        }

        if (best.hasHeader && best.roomCol == 0 && best.serialCol == 0) {
            best.roomCol = 1;
        }
        return best;
    }

    private boolean isRoomHeader(String h) {
        return h.contains("room")
                || h.contains("hall")
                || h.equals("classroom")
                || h.equals("classno")
                || h.equals("venue");
    }

    private boolean isSkippableRow(String room) {
        if (room.length() > 35 || room.split("\\s+").length > 4 || room.endsWith(".")) {
            return true;
        }
        String lower = room.toLowerCase().replaceAll("[^a-z0-9]", "");
        return lower.equals("room")
                || lower.equals("roomno")
                || lower.equals("roomnumber")
                || lower.equals("hall")
                || lower.equals("hallno")
                || lower.equals("classroom")
                || lower.startsWith("total")
                || lower.startsWith("note");
    }
}
