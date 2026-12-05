package com.slashpromo.app;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Reads a range from the member's verified first edition, retaining printed page references. */
final class LongCaseQuestions {
    // Verified chapter boundary folios in the reviewed 844-page PDF; omitted blank folios shift the physical offset.
    static int offset(int printed){return printed>=685?14:printed>=159?15:16;}

    static final class Entry {
        final String question;
        final String answer;
        final int page;

        Entry(String question, String answer, int page) {
            this.question = question;
            this.answer = answer;
            this.page = page;
        }
    }

    static List<String> pages(PDDocument pdf, int first, int last) throws IOException {
        if(first>last||offset(first)!=offset(last))throw new IOException("Read one system at a time");
        final int front=offset(first);
        List<String> result = new ArrayList<>(Collections.nCopies(last - first + 1, ""));
        StringWriter pageBuffer = new StringWriter();
        PDFTextStripper strip = new PDFTextStripper() {
            @Override protected void processTextPosition(TextPosition text) {
                // The alternating margins of this edition carry vertical running titles and folios.
                float x = text.getXDirAdj();
                float width = text.getPageWidth();
                if (text.getDir() == 0 && x >= width * .05f && x < width * .95f) {
                    super.processTextPosition(text);
                }
            }

            @Override protected void endPage(PDPage page) throws IOException {
                super.endPage(page);
                result.set(getCurrentPageNo() - front - first, pageBuffer.toString().trim());
                pageBuffer.getBuffer().setLength(0);
            }
        };
        strip.setStartPage(first + front);
        strip.setEndPage(last + front);
        strip.setSortByPosition(true);
        strip.setLineSeparator("\n");
        strip.writeText(pdf, pageBuffer);
        return result;
    }

    static List<Entry> read(PDDocument pdf, int first, int last) throws IOException {
        return parse(pages(pdf, first, last), first);
    }

    static List<Entry> parse(List<String> pages, int first) {
        List<Entry> entries = new ArrayList<>();
        StringBuilder question = new StringBuilder();
        StringBuilder answer = new StringBuilder();
        boolean answering = false;
        int source = first;
        for (int i = 0; i < pages.size(); i++) {
            for (String line : pages.get(i).split("\n")) {
                String text = line.trim();
                if (text.isEmpty()) continue;
                String lower = text.toLowerCase(Locale.ROOT);
                boolean nextQuestion = text.startsWith("Q.");
                boolean section = lower.equals("related questions and answers")
                        || lower.startsWith("brief discussions about")
                        || lower.equals("read the following topics");
                if (nextQuestion || section) {
                    if (question.length() > 0 && answer.length() > 0) {
                        entries.add(new Entry(question.toString(), answer.toString(), source));
                    }
                    question.setLength(0);
                    answer.setLength(0);
                    answering = false;
                    source = first + i;
                    if (nextQuestion) question.append(text.substring(2).trim());
                } else if (text.startsWith("A.") && question.length() > 0) {
                    answering = true;
                    answer.append(text.substring(2).trim());
                } else if (question.length() > 0) {
                    StringBuilder target = answering ? answer : question;
                    if (target.length() > 0) target.append(answering ? '\n' : ' ');
                    target.append(text);
                }
            }
        }
        if (question.length() > 0 && answer.length() > 0) {
            entries.add(new Entry(question.toString(), answer.toString(), source));
        }
        return entries;
    }
}
