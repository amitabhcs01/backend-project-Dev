package com.example.demo;

import com.example.demo.service.ResumeParserService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
public class ResumeParserServiceTest {

    @Autowired
    private ResumeParserService resumeParserService;

    @Test
    public void testParsePdf() throws IOException {
        // Create a mock PDF document in memory
        byte[] pdfBytes;
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);

            try (PDPageContentStream contentStream = new PDPageContentStream(document, page)) {
                // Use standard PDF font
                PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
                contentStream.beginText();
                contentStream.setFont(font, 12);
                contentStream.newLineAtOffset(100, 700);
                
                // Write Name
                contentStream.showText("Alice Cooper");
                contentStream.newLineAtOffset(0, -20);
                
                // Write Details
                contentStream.showText("Software Engineer");
                contentStream.newLineAtOffset(0, -20);
                contentStream.showText("Email: alice.cooper@example.com");
                contentStream.newLineAtOffset(0, -20);
                contentStream.showText("Phone: +1-555-0199");
                
                contentStream.endText();
            }

            try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                document.save(baos);
                pdfBytes = baos.toByteArray();
            }
        }

        MockMultipartFile multipartFile = new MockMultipartFile(
            "file",
            "alice_resume.pdf",
            "application/pdf",
            pdfBytes
        );

        ResumeParserService.ParsedResume result = resumeParserService.parse(multipartFile);
        assertNotNull(result);
        assertEquals("Alice Cooper", result.name());
        assertEquals("alice.cooper@example.com", result.email());
    }

    @Test
    public void testParseDocx() throws IOException {
        // Create a mock DOCX document in memory
        byte[] docxBytes;
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            
            XWPFParagraph p1 = document.createParagraph();
            XWPFRun r1 = p1.createRun();
            r1.setText("Bob Builder");
            r1.addCarriageReturn();
            r1.setText("Senior Developer");
            r1.addCarriageReturn();
            r1.setText("Contact: bob.builder@example.com");
            r1.addCarriageReturn();
            r1.setText("Tel: 555-1234");

            document.write(baos);
            docxBytes = baos.toByteArray();
        }

        MockMultipartFile multipartFile = new MockMultipartFile(
            "file",
            "bob_resume.docx",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            docxBytes
        );

        ResumeParserService.ParsedResume result = resumeParserService.parse(multipartFile);
        assertNotNull(result);
        assertEquals("Bob Builder", result.name());
        assertEquals("bob.builder@example.com", result.email());
    }
}
