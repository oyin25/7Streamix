package org.mayweb.streamix;

public class ProductionCountry {
    public String isoCode = "";
    public String name = "";

    public ProductionCountry() {
    }

    public ProductionCountry(String isoCode, String name) {
        this.isoCode = isoCode == null ? "" : isoCode.trim();
        this.name = name == null ? "" : name.trim();
    }
}
