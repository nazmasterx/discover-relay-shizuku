package dev.novaclient;

/** No Android required. An unavailable service must not be interpreted as a rejection. */
public class FindingTest {
    public static void main(String[] args) {
        Finding denied = Finding.google("Google declined the connection");
        assert denied.tone == Finding.WARNING && denied.state.equals("Declined");
        assert denied.text().contains("onNullBinding");
        Finding attached = Finding.google("Native panel attached");
        assert attached.tone == Finding.POSITIVE && attached.state.equals("Attached");
        for (String message : new String[]{"No panel response","No reply from Google","Connection denied by Android",
                "Google app unavailable","Native service unavailable","Unexpected service response",
                "Window request failed", "Incompatible overlay interface", "Native service connected",
                "Test window unavailable", "Google detached the panel"}) {
            Finding f = Finding.google(message);
            assert f.tone == Finding.UNKNOWN && !f.state.equals("Declined") && !f.state.equals("Attached");
        }
        System.out.println("Diagnostic classification passed");
    }
}
