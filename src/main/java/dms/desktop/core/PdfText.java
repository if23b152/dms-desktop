package dms.desktop.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** Extracts the words of a PDF locally – no backend or OCR needed for text PDFs. */
public final class PdfText {

    private PdfText() {
    }

    public static List<String> words(Path pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            String text = new PDFTextStripper().getText(document);
            return Arrays.stream(text.split("\\s+"))
                    .map(String::strip)
                    .filter(w -> !w.isEmpty())
                    .toList();
        }
    }

    public static int pageCount(Path pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            return document.getNumberOfPages();
        }
    }
}
