package com.sacdj.reachthrough;

/** Bits of server info other modules read (tab list header/footer, set by ClientPacketListenerMixin). */
public final class ServerInfo {
    public static volatile String tabHeader = "", tabFooter = "";

    private ServerInfo() {}
}
