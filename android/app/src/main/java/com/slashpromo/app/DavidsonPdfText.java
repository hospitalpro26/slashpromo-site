package com.slashpromo.app;

import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.COSBase;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.io.RandomAccessBufferedFileInputStream;
import com.tom_roush.pdfbox.io.ScratchFile;
import com.tom_roush.pdfbox.pdfparser.PDFParser;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripperByArea;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Bounded, cancellable extraction. The original PDF is read directly, never copied into RAM. */
final class DavidsonPdfText extends PDFTextStripperByArea {
    private final Map<String, Map<Integer, String>> glyphsByFont;
    private final Set<String> excludedFonts;
    DavidsonPdfText() throws IOException { this(Collections.emptyMap()); }
    DavidsonPdfText(Map<String, Map<Integer, String>> glyphsByFont) throws IOException {
        this(glyphsByFont, Collections.emptySet(), true);
    }
    DavidsonPdfText(Map<String, Map<Integer, String>> glyphsByFont, Set<String> excludedFonts,
                    boolean sortByPosition) throws IOException {
        this.glyphsByFont = glyphsByFont;
        this.excludedFonts = excludedFonts;
        setSortByPosition(sortByPosition);
    }

    @Override protected void processTextPosition(TextPosition position) {
        // A verified graphic legend may overlap a body-text crop. Exclude only its exact source
        // font; the original-layout illustration still contains the unmodified legend.
        if (position.getFont() != null && excludedFonts.contains(position.getFont().getName())) return;
        super.processTextPosition(replaceFontGlyphs(position, glyphsByFont));
    }

    /** Some source fonts assign different ligatures to the same private-use character. */
    static TextPosition replaceFontGlyphs(TextPosition position, Map<String, Map<Integer, String>> fonts) {
        if (fonts.isEmpty() || position.getFont() == null) return position;
        Map<Integer, String> replacements = fonts.get(position.getFont().getName());
        if (replacements == null || replacements.isEmpty()) return position;
        String original = position.getUnicode();
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < original.length();) {
            int code = original.codePointAt(i); i += Character.charCount(code);
            String replacement = replacements.get(code);
            if (replacement == null) text.appendCodePoint(code); else text.append(replacement);
        }
        if (original.contentEquals(text)) return position;
        // Retain the original glyph's metrics and font so region boundaries and reading order
        // remain unchanged. Only its verified Unicode representation is replaced.
        return copy(position, text.toString(), position.getHeightDir());
    }

    private static TextPosition copy(TextPosition position, String text, float height) {
        return new TextPosition(position.getRotation(), position.getPageWidth(), position.getPageHeight(),
                position.getTextMatrix(), position.getEndX(), position.getEndY(), height,
                position.getIndividualWidths()[0], position.getWidthOfSpace(), text,
                position.getCharacterCodes(), position.getFont(), position.getFontSize(), (int)position.getFontSizeInPt());
    }

    static void check() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Text preparation cancelled");
    }

    @Override protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
        check();
        super.processOperator(operator, operands);
    }

    static PDDocument open(File source, File privateDirectory) throws IOException {
        check();
        InterruptibleFile input = new InterruptibleFile(source);
        ScratchFile scratch = null;
        boolean opened = false;
        try {
            // A small bounded memory buffer avoids a disk write for every small decoded text stream.
            scratch = new ScratchFile(MemoryUsageSetting.setupMixed(8L * 1024 * 1024).setTempDir(privateDirectory));
            PDFParser parser = new PDFParser(input, scratch);
            parser.parse();
            check();
            PDDocument document = parser.getPDDocument();
            opened = true;
            return document;
        } finally {
            if (!opened) {
                try { input.close(); } finally { if (scratch != null) scratch.close(); }
            }
        }
    }

    /** Cancellation is also honored while the parser is loading the document or a font. */
    private static final class InterruptibleFile extends RandomAccessBufferedFileInputStream {
        private boolean ready;
        InterruptibleFile(File file) throws IOException { super(file); ready = true; }
        @Override public int read() throws IOException { check(); return super.read(); }
        @Override public int read(byte[] bytes, int offset, int length) throws IOException {
            check(); return super.read(bytes, offset, length);
        }
        @Override public void seek(long position) throws IOException {
            // The base constructor calls seek before this object can be closed by open().
            if (ready) check();
            super.seek(position);
        }
        @Override public long length() throws IOException { check(); return super.length(); }
    }
}
