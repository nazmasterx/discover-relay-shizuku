package dev.novaclient;

import java.io.Serializable;

/** UI labels also form the user-controlled plain-text report. */
final class Finding implements Serializable {
    private static final long serialVersionUID = 5L;
    static final int NEUTRAL = 0, POSITIVE = 1, WARNING = 2, UNKNOWN = 3;
    final String title, state, summary, detail;
    final int tone;

    Finding(String title, String state, String summary, String detail, int tone) {
        this.title = title;
        this.state = state;
        this.summary = summary;
        this.detail = detail;
        this.tone = tone;
    }

    static Finding unknown(String title) {
        return new Finding(title, "Inconclusive", "This check could not finish.",
                "No conclusion can be drawn from this check.", UNKNOWN);
    }

    String text() { return title + "  ·  " + state + "\n" + summary + "\n" + detail; }

    static Finding google(String message) {
        String title = "Google Discover";
        if ("Google declined the connection".equals(message)) {
            return new Finding(title, "Declined", "The Google app returned no launcher connection.",
                    "Android reported onNullBinding before a window could be attached. This result applies to this checker. Keep your current companion installed.",
                    WARNING);
        }
        if ("Native panel attached".equals(message)) {
            return new Finding(title, "Attached", "Google accepted the test window.",
                    "The panel reported attachment to the checker. A preview can confirm visible cards. Nova needs its own connection.", POSITIVE);
        }
        if ("Google app unavailable".equals(message)) {
            return new Finding(title, "Unavailable", "The Google app was not visible to this checker.",
                    "No Google service was contacted. Other local tests still run.", UNKNOWN);
        }
        if ("No panel response".equals(message)) {
            return new Finding(title, "No attachment", "Google connected but did not confirm a panel.",
                    "The attachment deadline expired. Access to the feed remains unconfirmed.", UNKNOWN);
        }
        return new Finding(title, "Unconfirmed", message + ".", "No live panel was verified for this window.", UNKNOWN);
    }
}
