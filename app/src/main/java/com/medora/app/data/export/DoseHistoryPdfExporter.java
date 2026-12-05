package com.medora.app.data.export;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;

import com.medora.app.data.room.DoseOccurrenceEntity;
import com.medora.app.data.room.MedicationEntity;
import com.medora.app.domain.AdherenceReportInsight;
import com.medora.app.domain.AdherenceSummary;
import com.medora.app.domain.MedicationAdherenceBreakdown;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** User-initiated local export of one medicine's reported dose history. */
public final class DoseHistoryPdfExporter {
    private static final int PAGE_WIDTH = 595;
    private static final int PAGE_HEIGHT = 842;
    private static final int LEFT = 48;
    private static final int RIGHT = 547;
    private static final int BOTTOM = 790;
    private static final ZoneId ZONE = ZoneId.systemDefault();
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.getDefault());
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.getDefault());
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault());

    private DoseHistoryPdfExporter() {}

    public static void export(Context context, Uri destination, MedicationEntity medication,
            List<DoseOccurrenceEntity> history) throws IOException {
        PdfDocument document = new PdfDocument();
        try (OutputStream output = context.getContentResolver().openOutputStream(destination, "w")) {
            if (output == null) throw new IOException("Unable to open the selected file");
            PageState page = startPage(document, 1, medication);
            if (history.isEmpty()) {
                drawWrapped(page.canvas, bodyPaint(), "No dose records are available for this medicine.", LEFT, page.y, RIGHT - LEFT, 19);
            } else {
                for (DoseOccurrenceEntity occurrence : history) {
                    if (page.y > BOTTOM - 80) {
                        document.finishPage(page.page);
                        page = startPage(document, page.number + 1, medication);
                    }
                    String scheduled = Instant.ofEpochMilli(occurrence.scheduledAtEpochMs).atZone(ZONE).format(DATE_TIME);
                    drawWrapped(page.canvas, bodyPaint(), "Scheduled: " + scheduled, LEFT, page.y, RIGHT - LEFT, 20);
                    page.y += 26;
                    String status = switch (occurrence.status) {
                        case "TAKEN" -> "Taken (reported)";
                        case "MARKED_NOT_TAKEN" -> "Did not take (reported)";
                        default -> "Not recorded";
                    };
                    drawWrapped(page.canvas, boldPaint(), status, LEFT, page.y, RIGHT - LEFT, 20);
                    page.y += 22;
                    if (occurrence.recordedAtEpochMs != null) {
                        String recorded = Instant.ofEpochMilli(occurrence.recordedAtEpochMs).atZone(ZONE).format(DATE_TIME);
                        drawWrapped(page.canvas, bodyPaint(), "Recorded: " + recorded, LEFT, page.y, RIGHT - LEFT, 18);
                        page.y += 20;
                    }
                    page.canvas.drawLine(LEFT, page.y, RIGHT, page.y, linePaint());
                    page.y += 17;
                }
            }
            document.finishPage(page.page);
            document.writeTo(output);
        } finally {
            document.close();
        }
    }

    public static void exportAdherenceReport(
            Context context,
            Uri destination,
            String periodLabel,
            String dateRangeLabel,
            AdherenceSummary summary,
            List<MedicationAdherenceBreakdown> breakdowns,
            List<AdherenceReportInsight> insights) throws IOException {
        PdfDocument document = new PdfDocument();
        try (OutputStream output = context.getContentResolver().openOutputStream(destination, "w")) {
            if (output == null) throw new IOException("Unable to open the selected file");
            PageState page = startReportPage(document, 1, periodLabel, dateRangeLabel);

            drawWrapped(page.canvas, boldPaint(), "Summary (" + periodLabel + ")", LEFT, page.y, RIGHT - LEFT, 20);
            page.y += 22;
            String adhText = summary.reportedTakingRatePercent().isPresent()
                    ? String.format(Locale.getDefault(), "%.1f%%", summary.reportedTakingRatePercent().getAsDouble())
                    : "No outcomes recorded yet";
            String covText = summary.recordingCoveragePercent().isPresent()
                    ? String.format(Locale.getDefault(), "%.1f%%", summary.recordingCoveragePercent().getAsDouble())
                    : "Not available";
            drawWrapped(page.canvas, bodyPaint(),
                    "Eligible doses: " + summary.getEligibleDue()
                            + "  |  Taken: " + summary.getTaken()
                            + "  |  Did not take: " + summary.getMarkedNotTaken()
                            + "  |  Not recorded: " + summary.getUnconfirmed(),
                    LEFT, page.y, RIGHT - LEFT, 18);
            page.y += 26;
            drawWrapped(page.canvas, boldPaint(),
                    "Recorded Adherence: " + adhText + "  |  Recording Coverage: " + covText,
                    LEFT, page.y, RIGHT - LEFT, 18);
            page.y += 28;
            page.canvas.drawLine(LEFT, page.y, RIGHT, page.y, linePaint());
            page.y += 22;

            drawWrapped(page.canvas, boldPaint(), "Medication-wise breakdown", LEFT, page.y, RIGHT - LEFT, 20);
            page.y += 24;
            if (breakdowns == null || breakdowns.isEmpty()) {
                drawWrapped(page.canvas, bodyPaint(), "No eligible scheduled doses in this period.", LEFT, page.y, RIGHT - LEFT, 18);
                page.y += 24;
            } else {
                for (MedicationAdherenceBreakdown item : breakdowns) {
                    if (page.y > BOTTOM - 70) {
                        document.finishPage(page.page);
                        page = startReportPage(document, page.number + 1, periodLabel, dateRangeLabel);
                    }
                    AdherenceSummary ms = item.getSummary();
                    String medAdh = ms.reportedTakingRatePercent().isPresent()
                            ? String.format(Locale.getDefault(), "%.0f%%", ms.reportedTakingRatePercent().getAsDouble())
                            : "—";
                    String medCov = ms.recordingCoveragePercent().isPresent()
                            ? String.format(Locale.getDefault(), "%.0f%%", ms.recordingCoveragePercent().getAsDouble())
                            : "—";
                    String title = item.getMedicationName()
                            + (item.getDosage() != null && !item.getDosage().trim().isEmpty() ? " (" + item.getDosage() + ")" : "");
                    drawWrapped(page.canvas, boldPaint(), title, LEFT, page.y, RIGHT - LEFT, 18);
                    page.y += 20;
                    drawWrapped(page.canvas, bodyPaint(),
                            "Eligible: " + ms.getEligibleDue()
                                    + "  |  Taken: " + ms.getTaken()
                                    + "  |  Not taken: " + ms.getMarkedNotTaken()
                                    + "  |  Not recorded: " + ms.getUnconfirmed()
                                    + "  |  Adherence: " + medAdh + "  |  Coverage: " + medCov,
                            LEFT, page.y, RIGHT - LEFT, 18);
                    page.y += 30;
                }
            }

            if (insights != null && !insights.isEmpty()) {
                if (page.y > BOTTOM - 90) {
                    document.finishPage(page.page);
                    page = startReportPage(document, page.number + 1, periodLabel, dateRangeLabel);
                }
                page.canvas.drawLine(LEFT, page.y, RIGHT, page.y, linePaint());
                page.y += 22;
                drawWrapped(page.canvas, boldPaint(), "Period observations", LEFT, page.y, RIGHT - LEFT, 20);
                page.y += 22;
                for (AdherenceReportInsight insight : insights) {
                    if (page.y > BOTTOM - 60) {
                        document.finishPage(page.page);
                        page = startReportPage(document, page.number + 1, periodLabel, dateRangeLabel);
                    }
                    drawWrapped(page.canvas, boldPaint(), insight.getTitle(), LEFT, page.y, RIGHT - LEFT, 18);
                    page.y += 18;
                    drawWrapped(page.canvas, bodyPaint(), insight.getDetail(), LEFT, page.y, RIGHT - LEFT, 18);
                    page.y += 32;
                }
            }

            document.finishPage(page.page);
            document.writeTo(output);
        } finally {
            document.close();
        }
    }

    private static PageState startReportPage(PdfDocument document, int pageNumber, String periodLabel, String dateRangeLabel) {
        PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create());
        Canvas canvas = page.getCanvas();
        int y = 58;
        drawWrapped(canvas, titlePaint(), "MEDORA adherence report", LEFT, y, RIGHT - LEFT, 30);
        y += 38;
        drawWrapped(canvas, boldPaint(), periodLabel + " · " + dateRangeLabel, LEFT, y, RIGHT - LEFT, 20);
        y += 24;
        drawWrapped(canvas, notePaint(),
                "Recording Coverage = (Taken + Not Taken) / Eligible Doses x 100. Recorded Adherence = Taken / (Taken + Not Taken) x 100. Unrecorded doses are never counted as missed or taken.",
                LEFT, y, RIGHT - LEFT, 16);
        y += 52;
        canvas.drawLine(LEFT, y, RIGHT, y, linePaint());
        y += 22;
        drawWrapped(canvas, notePaint(), "Created " + Instant.now().atZone(ZONE).format(DATE_TIME), LEFT, PAGE_HEIGHT - 32, RIGHT - LEFT, 14);
        return new PageState(page, pageNumber, y);
    }

    private static PageState startPage(PdfDocument document, int pageNumber, MedicationEntity medication) {
        PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create());
        Canvas canvas = page.getCanvas();
        int y = 58;
        drawWrapped(canvas, titlePaint(), "MEDORA dose history", LEFT, y, RIGHT - LEFT, 30);
        y += 42;
        drawWrapped(canvas, boldPaint(), medication.name, LEFT, y, RIGHT - LEFT, 21);
        y += 25;
        drawWrapped(canvas, bodyPaint(), safe(medication.dosage) + " · " + medication.dosageForm, LEFT, y, RIGHT - LEFT, 18);
        y += 32;
        drawWrapped(canvas, notePaint(), "Dose outcomes are self-reported; they do not verify that medicine was taken. Not recorded means no outcome was entered.", LEFT, y, RIGHT - LEFT, 16);
        y += 50;
        canvas.drawLine(LEFT, y, RIGHT, y, linePaint());
        y += 25;
        drawWrapped(canvas, notePaint(), "Created " + Instant.now().atZone(ZONE).format(DATE_TIME), LEFT, PAGE_HEIGHT - 32, RIGHT - LEFT, 14);
        drawWrapped(canvas, notePaint(), DATE.format(Instant.now().atZone(ZONE)), LEFT, y, RIGHT - LEFT, 16);
        y += 27;
        return new PageState(page, pageNumber, y);
    }

    private static void drawWrapped(Canvas canvas, Paint paint, String value, int x, int baseline,
            int maxWidth, int lineHeight) {
        StringBuilder line = new StringBuilder();
        for (String word : value.split("\\s+")) {
            String candidate = line.length() == 0 ? word : line + " " + word;
            if (line.length() > 0 && paint.measureText(candidate) > maxWidth) {
                canvas.drawText(line.toString(), x, baseline, paint);
                baseline += lineHeight;
                line.setLength(0);
                line.append(word);
            } else {
                if (line.length() > 0) line.append(' ');
                line.append(word);
            }
        }
        if (line.length() > 0) canvas.drawText(line.toString(), x, baseline, paint);
    }

    private static String safe(String value) { return value == null || value.trim().isEmpty() ? "Not specified" : value; }
    private static Paint titlePaint() { return paint(0xff123b38, 24, true); }
    private static Paint boldPaint() { return paint(0xff213936, 14, true); }
    private static Paint bodyPaint() { return paint(0xff213936, 13, false); }
    private static Paint notePaint() { return paint(0xff63736f, 11, false); }
    private static Paint linePaint() { Paint p = paint(0xffdce4dc, 1, false); p.setStrokeWidth(1); return p; }
    private static Paint paint(int color, float size, boolean bold) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setTextSize(size);
        p.setTypeface(bold ? android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                : android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
        return p;
    }

    private static final class PageState {
        final PdfDocument.Page page;
        final Canvas canvas;
        final int number;
        int y;
        PageState(PdfDocument.Page page, int number, int y) {
            this.page = page;
            this.canvas = page.getCanvas();
            this.number = number;
            this.y = y;
        }
    }
}
