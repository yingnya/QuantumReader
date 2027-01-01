# Host-side HAP identity tests

Run with JDK17, Python cryptography and org.json.jar. Fixture creator generates independent ephemeral keys in memory. The fixtures are not Huawei-authorized installer packages; never install them. No private key is written.

```sh
work=$(mktemp -d)
python3 tests/identity/create-fixtures.py "$work/fixtures"
javac -cp /path/to/org.json.jar -d "$work/classes" tests/identity/android/util/Base64.java app/src/main/java/com/quantstrato/linkdirect/{Protocol,HapIdentity}.java tests/identity/HapIdentityTest.java
java -cp "$work/classes:/path/to/org.json.jar" com.quantstrato.linkdirect.HapIdentityTest "$work/fixtures"
```

Optional arguments 2 and 3: a local signed test HAP and an unsigned HAP. The supplied hardware test HAP and certificates are deliberately not in source. Base64.java is host-only, never Android app source.
