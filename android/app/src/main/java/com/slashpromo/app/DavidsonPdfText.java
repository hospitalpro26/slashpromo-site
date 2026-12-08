package com.slashpromo.app;

import com.tom_roush.pdfbox.contentstream.operator.Operator;
import com.tom_roush.pdfbox.cos.COSBase;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.io.RandomAccessBufferedFileInputStream;
import com.tom_roush.pdfbox.io.ScratchFile;
import com.tom_roush.pdfbox.pdfparser.PDFParser;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripperByArea;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.List;

/** Bounded, cancellable extraction. The original PDF is read directly, never copied into RAM. */
final class DavidsonPdfText extends PDFTextStripperByArea {
    DavidsonPdfText() throws IOException { setSortByPosition(true); }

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
