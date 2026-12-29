package com.example.cacher.agent;

public enum OperationType {
    CACHE_CONTENT("Cache İçeriği Güncelleme"),
    CLIENT_DEFINITION("Client"), EXTERNAL_SERVICE_DEFINITION("Dış Servis"),
    STALENESS_DEFINITION("Bayatlama"), REQUEST_TEMPLATE("İstek Şablonu"),
    RESPONSE_TEMPLATE("Yanıt Şablonu"), CACHE_WIZARD("Wizard");
    private final String label;
    OperationType(String label) { this.label=label; }
    public String label() { return label; }
}
