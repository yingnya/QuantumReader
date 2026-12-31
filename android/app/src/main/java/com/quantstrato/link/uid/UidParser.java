package com.quantstrato.link.uid;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only accepts exact 17-digit Huawei UIDs explicitly identified as such. */
public final class UidParser {
    private UidParser() {}
    private static final Pattern ID = Pattern.compile("^[0-9]{17}$");
    private static final Pattern LABEL = Pattern.compile("(?im)(?:^|[\\s：:])(?:开发者\\s*ID|Developer\\s+ID|华为账号\\s*(?:UID|ID)|华为帐号\\s*(?:UID|ID)|HUAWEI\\s+(?:Account|ID)\\s*(?:UID|ID)|账号\\s*UID|帐号\\s*UID)\\s*[：:：=]?\\s*([0-9]{17})(?![0-9A-Za-z])");

    public static String normalizeManual(String value) {
        if (value == null) return null;
        String v = value.trim();
        return ID.matcher(v).matches() ? v : null;
    }
    public static String parseLabeledText(String text) {
        if (text == null) return null;
        Matcher m=LABEL.matcher(text); Set<String> ids=new LinkedHashSet<>();
        while (m.find()) ids.add(m.group(1));
        return ids.size()==1 ? ids.iterator().next() : null;
    }

    /** Page script only returns distinct explicitly-labelled UID candidates, never the surrounding page. */
    public static String extractionScript() {
        return "(function(){var t=document.body?document.body.innerText:'';"
            +"var r=/(?:^|[\\s：:])(?:开发者\\s*ID|Developer\\s+ID|华为账号\\s*(?:UID|ID)|华为帐号\\s*(?:UID|ID)|HUAWEI\\s+(?:Account|ID)\\s*(?:UID|ID)|账号\\s*UID|帐号\\s*UID)\\s*[：:=]?\\s*([0-9]{17})(?![0-9A-Za-z])/gim;"
            +"var m,d={};while((m=r.exec(t))!==null){d[m[1]]=true;}"
            +"return JSON.stringify(Object.keys(d));})()";
    }
}
