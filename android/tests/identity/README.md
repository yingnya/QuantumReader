# Host-side HAP identity tests

Run with JDK17, Python cryptography and org.json.jar. Fixture creator generates independent ephemeral keys in memory. The fixtures are not Huawei-authorized installer packages; never install them. No private key is written.

```sh
work=$(mktemp -d)
python3 tests/identity/create-fixtures.py "$work/fixtures"
javac -cp /path/to/org.json.jar -d "$work/classes" tests/identity/android/util/Base64.java app/src/main/java/com/quantstrato/linkdirect/{Protocol,HapIdentity}.java tests/identity/HapIdentityTest.java
java -cp "$work/classes:/path/to/org.json.jar" com.quantstrato.linkdirect.HapIdentityTest "$work/fixtures"
```

Optional arguments 2 and 3: a local signed test HAP and an unsigned HAP. The supplied hardware test HAP and certificates are deliberately not in source. Base64.java is host-only, never Android app source.

## Lite BIN v1000 regression (0.4.13)

The fixture generator also creates synthetic inner-only `signed.bin` ZIPs, data-descriptor and outer+inner variants, and intentionally corrupted fixtures. They are non-installable and use ephemeral keys. The same `HapIdentityTest` command runs all variants.

For private real-HAP testing, optionally compile `tests/identity/ActualHapIdentityTest.java` alongside the existing classes and run with pairs of file paths: signed HAP and independently derived `package_Base64(uncompressed P-256 public key)` text file. The helper logs only pass/fail per index, never a real identity; keep those local fixture files outside the source tree.
