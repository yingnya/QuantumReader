# 0.4.2 Beta (versionCode 10)
- Modern batch transfer only: 30-second commit inactivity limit, optional strictly increasing r_saving progress extends inactivity but no later than 90 seconds total. Progress is not treated as a receipt.
- On timeout ask r_have, retry once after 5 seconds. Strict matching committed receipt or late r_done required; false/timeout aborts the batch instead of blindly retrying. Existing legacy transfer timing preserved.
- CommitTimeoutTest checks the exact 9947B/3450 chars/20 chunks case, malformed/duplicate progress, bounded total and delayed completion. Existing 8 independent JVM suites pass.
- External host cross-end test with Watch 1.0.29: mock read/write API caps at 4096 bytes, delayed chapter part callbacks 1.5 seconds each, 9947B/3450 chars completed in 15.6 simulated seconds; existing 8 integration cases pass. Actual GT3 timing unverified.
