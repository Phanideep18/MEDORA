package com.medora.app.domain;

/** User-reported outcome; UNCONFIRMED is never an inferred failure. */
public enum DoseStatus {
    TAKEN,
    MARKED_NOT_TAKEN,
    UNCONFIRMED
}
