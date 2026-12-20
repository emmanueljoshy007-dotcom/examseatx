package com.examseatx.controller;

import com.examseatx.model.Student;
import com.examseatx.repository.StudentRepository;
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

class StudentControllerUploadTest {

    @Test
    @SuppressWarnings("unchecked")
    void testUploadXlsxWithTitleRowSerialNoNumericRegNoAndExamType() throws Exception {
        StudentRepository repo = mock(StudentRepository.class);
        when(repo.findAllRollNumbersUpper()).thenReturn(Collections.emptyList());
        when(repo.findAllEmailsLower()).thenReturn(Collections.emptyList());
        when(repo.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        StudentController controller = new StudentController(repo);

        byte[] xlsxBytes;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Students");

            Row banner = sheet.createRow(0);
            banner.createCell(0).setCellValue("ABC ENGINEERING COLLEGE - SEM 5 EXAM LIST");

            Row header = sheet.createRow(1);
            header.createCell(0).setCellValue("Sl. No");
            header.createCell(1).setCellValue("Register No");
            header.createCell(2).setCellValue("Semester");
            header.createCell(3).setCellValue("Branch Code");
            header.createCell(4).setCellValue("Department");
            header.createCell(5).setCellValue("Exam Type");

            Row r1 = sheet.createRow(2);
            r1.createCell(0).setCellValue(1);
            r1.createCell(1).setCellValue(210101234567d);
            r1.createCell(2).setCellValue(5);
            r1.createCell(3).setCellValue("it");
            r1.createCell(4).setCellValue("Information Technology");
            r1.createCell(5).setCellValue("Regular");

            Row r2 = sheet.createRow(3);
            r2.createCell(0).setCellValue(2);
            r2.createCell(1).setCellValue("REG2024002");
            r2.createCell(2).setCellValue("VII");
            r2.createCell(3).setCellValue("CS");
            r2.createCell(4).setCellValue("Computer Science");
            r2.createCell(5).setCellValue("Supplementary");

            Row dup = sheet.createRow(4);
            dup.createCell(0).setCellValue(3);
            dup.createCell(1).setCellValue("REG2024002");
            dup.createCell(2).setCellValue(7);
            dup.createCell(3).setCellValue("CS");
            dup.createCell(4).setCellValue("Computer Science");
            dup.createCell(5).setCellValue("Regular");

            wb.write(out);
            xlsxBytes = out.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "students.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                xlsxBytes
        );

        ResponseEntity<Map<String, Object>> response = controller.uploadStudentsCsv(file);
        assertEquals(200, response.getStatusCode().value());
        assertEquals(2, response.getBody().get("importedCount"));
        assertEquals(1, response.getBody().get("skippedDuplicates"));

        ArgumentCaptor<List<Student>> captor = ArgumentCaptor.forClass(List.class);
        verify(repo).saveAll(captor.capture());
        List<Student> saved = captor.getValue();
        assertEquals(2, saved.size());

        assertEquals("210101234567", saved.get(0).getRollNumber());
        assertEquals(5, saved.get(0).getSemester());
        assertEquals("IT", saved.get(0).getBranchCode());
        assertEquals("Information Technology", saved.get(0).getDepartment());
        assertEquals("Regular", saved.get(0).getExamType());

        assertEquals("REG2024002", saved.get(1).getRollNumber());
        assertEquals(7, saved.get(1).getSemester());
        assertEquals("CS", saved.get(1).getBranchCode());
        assertEquals("Computer Science", saved.get(1).getDepartment());
        assertEquals("Supplementary", saved.get(1).getExamType());
    }

    @Test
    @SuppressWarnings("unchecked")
    void testMultiSheetWorkbookSkipsReadmeAndPlaceholderSheets() throws Exception {
        StudentRepository repo = mock(StudentRepository.class);
        when(repo.findAllRollNumbersUpper()).thenReturn(Collections.emptyList());
        when(repo.findAllEmailsLower()).thenReturn(Collections.emptyList());
        when(repo.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        StudentController controller = new StudentController(repo);

        byte[] xlsxBytes;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            // Sheet 0: README / Notes prose (just like the user's real workbook!)
            Sheet notes = wb.createSheet("Notes");
            notes.createRow(0).createCell(0).setCellValue("WORKBOOK PREPARED FROM THE UPLOADED 4-PAGE ADOBE SCAN PDF.");
            notes.createRow(1).createCell(0).setCellValue("REGISTER-NUMBER RANGES HAVE BEEN EXPANDED INTO ONE ROW PER REGISTER NUMBER.");
            notes.createRow(2).createCell(0).setCellValue("BRANCH CODE IS TAKEN FROM THE REGISTER NUMBER SUFFIX. DEPARTMENT NAMES: AD, CS, CSD.");

            // Sheet 1: Actual student sheet 29-04-2026
            Sheet s1 = wb.createSheet("29-04-2026");
            Row h1 = s1.createRow(0);
            h1.createCell(0).setCellValue("Register No");
            h1.createCell(1).setCellValue("Semester");
            h1.createCell(2).setCellValue("Branch Code");
            h1.createCell(3).setCellValue("Department");
            h1.createCell(4).setCellValue("Exam Type");

            Row d1 = s1.createRow(1);
            d1.createCell(0).setCellValue("VJC23CS001");
            d1.createCell(1).setCellValue(6);
            d1.createCell(2).setCellValue("CS");
            d1.createCell(3).setCellValue("CS");
            d1.createCell(4).setCellValue("Regular");

            // Sheet 2: Placeholder sheet
            Sheet placeholder = wb.createSheet("08-05-2026");
            placeholder.createRow(0).createCell(0).setCellValue("8 MAY 2026 IS NOT INCLUDED IN THE UPLOADED PDF. PLACEHOLDER SHEET.");

            // Sheet 3: Actual student sheet 12-05-2026
            Sheet s2 = wb.createSheet("12-05-2026");
            Row h2 = s2.createRow(0);
            h2.createCell(0).setCellValue("Register No");
            h2.createCell(1).setCellValue("Semester");
            h2.createCell(2).setCellValue("Branch Code");
            h2.createCell(3).setCellValue("Department");
            h2.createCell(4).setCellValue("Exam Type");

            Row d2 = s2.createRow(1);
            d2.createCell(0).setCellValue("LVJC21AD005");
            d2.createCell(1).setCellValue(6);
            d2.createCell(2).setCellValue("AD");
            d2.createCell(3).setCellValue("AD");
            d2.createCell(4).setCellValue("Supplementary");

            wb.write(out);
            xlsxBytes = out.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "seating_workbook.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                xlsxBytes
        );

        ResponseEntity<Map<String, Object>> response = controller.uploadStudentsCsv(file);
        assertEquals(200, response.getStatusCode().value());
        assertEquals(2, response.getBody().get("importedCount"));

        ArgumentCaptor<List<Student>> captor = ArgumentCaptor.forClass(List.class);
        verify(repo).saveAll(captor.capture());
        List<Student> saved = captor.getValue();
        assertEquals(2, saved.size());
        assertEquals("VJC23CS001", saved.get(0).getRollNumber());
        assertEquals("LVJC21AD005", saved.get(1).getRollNumber());
        assertEquals("Supplementary", saved.get(1).getExamType());
    }
}
