package edu.ieu.se302.examscheduler.logic;

import edu.ieu.se302.examscheduler.model.ExamSchedule;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

public class PdfExporter {

    private static final int LINES_PER_PAGE = 40;

    public void exportToPdf(ExamSchedule schedule, File file) {
        List<String> lines = new ScheduleExporter().buildLines(schedule);
        PDRectangle size = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.COURIER);

        try (PDDocument document = new PDDocument()) {
            for (int start = 0; start < lines.size(); start += LINES_PER_PAGE) {
                PDPage page = new PDPage(size);
                document.addPage(page);
                try (PDPageContentStream out = new PDPageContentStream(document, page)) {
                    out.beginText();
                    out.setFont(font, 9);
                    out.setLeading(12);
                    out.newLineAtOffset(30, size.getHeight() - 40);
                    int end = Math.min(start + LINES_PER_PAGE, lines.size());
                    for (int i = start; i < end; i++) {
                        out.showText(toAscii(lines.get(i)));
                        out.newLine();
                    }
                    out.endText();
                }
            }
            document.save(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String toAscii(String text) {
        return text.replace('ğ', 'g').replace('Ğ', 'G')
                .replace('ş', 's').replace('Ş', 'S')
                .replace('ı', 'i').replace('İ', 'I')
                .replace('ö', 'o').replace('Ö', 'O')
                .replace('ü', 'u').replace('Ü', 'U')
                .replace('ç', 'c').replace('Ç', 'C')
                .replaceAll("[^\\x20-\\x7E]", "?");
    }
}
