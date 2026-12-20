package com.examseatx.controller;

import com.examseatx.model.Classroom;
import com.examseatx.repository.ClassroomRepository;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClassroomControllerUploadTest {

    @Test
    @SuppressWarnings("unchecked")
    void testUploadClassroomsXlsxWithBenchesAndSeats() throws Exception {
        ClassroomRepository repo = mock(ClassroomRepository.class);
        when(repo.findAllRoomNumbersUpper()).thenReturn(Collections.emptyList());
        when(repo.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        ClassroomController controller = new ClassroomController(repo);

        byte[] xlsxBytes;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            // Sheet 0: Notes sheet (should be skipped automatically)
            Sheet notes = wb.createSheet("Notes");
            notes.createRow(0).createCell(0).setCellValue("CLASSROOM INVENTORY NOTES.");

            // Sheet 1: Rooms with Benches
            Sheet rooms = wb.createSheet("Halls");
            Row header = rooms.createRow(0);
            header.createCell(0).setCellValue("Sl. No");
            header.createCell(1).setCellValue("Room Number");
            header.createCell(2).setCellValue("Building");
            header.createCell(3).setCellValue("Floor");
            header.createCell(4).setCellValue("Number of Benches");
            header.createCell(5).setCellValue("Notes");

            Row r1 = rooms.createRow(1);
            r1.createCell(0).setCellValue(1);
            r1.createCell(1).setCellValue("C-101");
            r1.createCell(2).setCellValue("Main Block");
            r1.createCell(3).setCellValue(1);
            r1.createCell(4).setCellValue(20);
            r1.createCell(5).setCellValue("North Wing");

            // Duplicate room (should skip)
            Row dup = rooms.createRow(2);
            dup.createCell(0).setCellValue(2);
            dup.createCell(1).setCellValue("C-101");
            dup.createCell(2).setCellValue("Main Block");
            dup.createCell(3).setCellValue(1);
            dup.createCell(4).setCellValue(20);

            // Sheet 2: Rooms specifying Seats / Capacity instead of Benches
            Sheet alt = wb.createSheet("Labs");
            Row h2 = alt.createRow(0);
            h2.createCell(0).setCellValue("Hall");
            h2.createCell(1).setCellValue("Capacity");

            Row r2 = alt.createRow(1);
            r2.createCell(0).setCellValue("C-214");
            r2.createCell(1).setCellValue(30);

            wb.write(out);
            xlsxBytes = out.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "classrooms.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                xlsxBytes
        );

        ResponseEntity<Map<String, Object>> response = controller.uploadClassrooms(file);
        assertEquals(200, response.getStatusCode().value());
        assertEquals(2, response.getBody().get("importedCount"));
        assertEquals(1, response.getBody().get("skippedDuplicates"));

        ArgumentCaptor<List<Classroom>> captor = ArgumentCaptor.forClass(List.class);
        verify(repo).saveAll(captor.capture());
        List<Classroom> saved = captor.getValue();
        assertEquals(2, saved.size());

        assertEquals("C-101", saved.get(0).getRoomNumber());
        assertEquals(20, saved.get(0).getBenches());
        assertEquals(40, saved.get(0).getCapacity());
        assertEquals("Main Block", saved.get(0).getBuilding());
        assertEquals(1, saved.get(0).getFloor());

        assertEquals("C-214", saved.get(1).getRoomNumber());
        assertEquals(15, saved.get(1).getBenches());
        assertEquals(30, saved.get(1).getCapacity());
    }
}
