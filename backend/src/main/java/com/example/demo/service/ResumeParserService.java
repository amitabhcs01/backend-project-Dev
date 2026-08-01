package com.example.demo.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ResumeParserService {

    public record ParsedResume(String name, String email, int rawTextLength) {}

    public ParsedResume parse(MultipartFile file) throws IOException {
        String filename = file.getOriginalFilename();
        if (filename == null) {
            throw new IllegalArgumentException("Filename cannot be empty");
        }

        String text;
        if (filename.toLowerCase().endsWith(".pdf")) {
            text = parsePdf(file.getInputStream());
        } else if (filename.toLowerCase().endsWith(".docx")) {
            text = parseDocx(file.getInputStream());
        } else {
            throw new IllegalArgumentException("Unsupported file format. Please upload a PDF or DOCX file.");
        }

        if (text == null || text.trim().isEmpty()) {
            throw new IllegalArgumentException("The uploaded file contains no readable text.");
        }

        String email = extractEmail(text);
        if (email == null) {
            throw new IllegalArgumentException("No valid email address could be found in the resume.");
        }

        String name = extractName(text);

        return new ParsedResume(name, email, text.length());
    }

    private String parsePdf(InputStream is) throws IOException {
        try (PDDocument document = Loader.loadPDF(is.readAllBytes())) {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }
    }

    private String parseDocx(InputStream is) throws IOException {
        try (XWPFDocument document = new XWPFDocument(is);
             XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
            return extractor.getText();
        }
    }

    private String extractEmail(String text) {
        // Standard email regex
        Pattern emailPattern = Pattern.compile("[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,7}");
        Matcher matcher = emailPattern.matcher(text);
        List<String> emails = new ArrayList<>();
        while (matcher.find()) {
            emails.add(matcher.group());
        }

        if (emails.isEmpty()) {
            return null;
        }
        if (emails.size() == 1) {
            return emails.get(0);
        }

        // If multiple emails found, try to locate one near header or labeled with 'email'
        String[] lines = text.split("\\r?\\n");
        
        // Check first 15 lines for emails
        int checkLines = Math.min(15, lines.length);
        for (int i = 0; i < checkLines; i++) {
            String line = lines[i];
            for (String email : emails) {
                if (line.contains(email)) {
                    return email;
                }
            }
        }

        // Check for line containing 'email' keyword
        for (String line : lines) {
            if (line.toLowerCase().contains("email")) {
                for (String email : emails) {
                    if (line.contains(email)) {
                        return email;
                    }
                }
            }
        }

        // Fallback to the first found email
        return emails.get(0);
    }

    private String extractName(String text) {
        String[] lines = text.split("\\r?\\n");
        List<String> nonEmptyLines = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                nonEmptyLines.add(trimmed);
            }
        }

        if (nonEmptyLines.isEmpty()) {
            return "Unknown Candidate";
        }

        // Pattern for 2 to 4 capitalized words (e.g. John Doe, Alice Smith)
        Pattern namePattern = Pattern.compile("^[A-Z][a-zA-Z]*(\\s+[A-Z][a-zA-Z]*){1,3}$");

        // Scan the first 5 non-empty lines for a good name candidate
        int scanCount = Math.min(5, nonEmptyLines.size());
        for (int i = 0; i < scanCount; i++) {
            String line = nonEmptyLines.get(i);
            String lower = line.toLowerCase();

            // Skip lines that have contact details or common meta words
            if (lower.contains("@") || lower.contains("http") || lower.contains("www.") ||
                    lower.contains("resume") || lower.contains("cv") || lower.contains("curriculum") ||
                    lower.contains("phone") || lower.contains("email") || lower.contains("portfolio") ||
                    lower.contains("contact") || line.matches(".*\\d{5,}.*")) {
                continue;
            }

            if (namePattern.matcher(line).matches()) {
                return line;
            }
        }

        // Second pass fallback: find first line that does not contain digits, emails, links, or common headers
        for (int i = 0; i < scanCount; i++) {
            String line = nonEmptyLines.get(i);
            String lower = line.toLowerCase();
            if (!lower.contains("@") && !lower.contains("http") && !lower.contains("resume") &&
                    !lower.contains("cv") && !line.matches(".*\\d.*") && line.length() > 2 && line.length() < 30) {
                return line;
            }
        }

        // Ultimate fallback: the first non-empty line (shortened to a reasonable length if huge)
        String fallback = nonEmptyLines.get(0);
        if (fallback.length() > 40) {
            return fallback.substring(0, 40) + "...";
        }
        return fallback;
    }
}
