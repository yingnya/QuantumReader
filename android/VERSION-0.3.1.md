# 0.3.1 Beta
- Shallow lavender Material-style UI, streamlined classic RFCOMM connection → read-only LinkParams → existing HiChain flow → benchmark → capacity.
- Keep original Android package and debug signer. No pairing reset or account setup. BLE remains an optional diagnostic.
- ReaderTransfer probes committed chapter metadata before sending, verifies book/ch/hash/bytes, and checks persistence after lost r_done. Unknown operation falls back to previous protocol. Capacity unknown is displayed without inventing a total.
- EPUB ZIP normalization is disk-streamed with expanded size cap; harmless duplicate images permitted, ambiguous required metadata/HTML rejected. EPUB3 NAV and EPUB2 NCX groups, spine order, target anchors, collapsible groups. Old book index preserved; old imports without groups remain ungrouped.
- Existing tests: BookStoreSmoke (51 MiB TXT under 64MiB max heap), GroupTest (duplicate cover/body and NAV/NCX anchors), ReaderTransferTest, BenchTest, ProtocolTest passed. Actual v0.3.1 Android/watch Bluetooth and UI not yet tested on hardware.
