package com.medora.app.domain;

/** Plain-language explanation of reminder timing and notification availability. */
public final class ReminderStatusMessage {
    private ReminderStatusMessage() {}

    public static String forPermissions(boolean exactAlarmAccess, boolean notificationsEnabled) {
        if (exactAlarmAccess && notificationsEnabled) {
            return "Reminders are ready. Android may still delay some alerts in power-saving conditions.";
        }
        if (exactAlarmAccess) {
            return "Exact alarm access is on, but notifications are off. Turn on MEDORA notifications to see reminder alerts.";
        }
        if (notificationsEnabled) {
            return "Notifications are on. Reminders may arrive later. Allow Alarms & reminders access for more accurate timing.";
        }
        return "Notifications are off, and reminders may arrive later. Turn on MEDORA notifications and allow Alarms & reminders access for more accurate timing.";
    }
}
