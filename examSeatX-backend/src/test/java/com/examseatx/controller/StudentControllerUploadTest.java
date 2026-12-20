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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class StudentControllerUploadTest {

    @Test
    @SuppressWarnings("unchecked")
    void testUploadXlsxWithTitleRowSerialNoNumericRegNoAndExamType() throws Exception {
        StudentRepository repo = mock(StudentRepository.class);
        when(repo.existsByRollNumber(anyString())).thenReturn(false);
        when(repo.existsByEmail(anyString())).thenReturn(false);
        when(repo.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        StudentController controller = new StudentController(repo);

        byte[] xlsxBytes;
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = wb.createSheet("Students");

            // Row 0: College title banner
            Row banner = sheet.createRow(0);
            banner.createCell(0).setCellValue("ABC ENGINEERING COLLEGE - SEM 5 EXAM LIST");

            // Row 1: Header row starting with Sl. No
            Row header = sheet.createRow(1);
            header.createCell(0).setCellValue("Sl. No");
            header.createCell(1).setCellValue("Register No");
            header.createCell(2).setCellValue("Semester");
            header.createCell(3).setCellValue("Branch Code");
            header.createCell(4).setCellValue("Department");
            header.createCell(5).setCellValue("Exam Type");

            // Row 2: Large numeric Register No + numeric semester
            Row r1 = sheet.createRow(2);
            r1.createCell(0).setCellValue(1);
            r1.createCell(1).setCellValue(210101234567d);
            r1.createCell(2).setCellValue(5);
            r1.createCell(3).setCellValue("it");
            r1.createCell(4).setCellValue("Information Technology");
            r1.createCell(5).setCellValue("Regular");

            // Row 3: String Register No + Roman numeral semester
            Row r2 = sheet.createRow(3);
            r2.createCell(0).setCellValue(2);
            r2.createCell(1).setCellValue("REG2024002");
            r2.createCell(2).setCellValue("VII");
            r2.createCell(3).setCellValue("CS");
            r2.createCell(4).setCellValue("Computer Science");
            r2.createCell(5).setCellValue("Supplementary");

            // Row 4: Duplicate Register No inside same file (should skip cleanly)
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
}
