package com.laoban.ingestion.domain;

import java.util.regex.Pattern;

public final class SourceIdentity {

    public static final String ID_PATTERN = "[A-Za-z0-9][A-Za-z0-9._:-]{0,127}";
    private static final Pattern ID = Pattern.compile(ID_PATTERN);

    private SourceIdentity() {}

    public static boolean validId(String value) {
        return value != null && ID.matcher(value).matches();
    }
}
