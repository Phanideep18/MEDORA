package com.medora.app.domain;

import java.util.Objects;

/** Conservative, data-driven observation for the selected adherence reporting period. */
public final class AdherenceReportInsight {
    public enum Tone {
        NEUTRAL,
        POSITIVE,
        ATTENTION
    }

    private final String title;
    private final String detail;
    private final Tone tone;

    public AdherenceReportInsight(String title, String detail, Tone tone) {
        this.title = Objects.requireNonNull(title, "title");
        this.detail = Objects.requireNonNull(detail, "detail");
        this.tone = Objects.requireNonNull(tone, "tone");
    }

    public String getTitle() { return title; }
    public String getDetail() { return detail; }
    public Tone getTone() { return tone; }
}
