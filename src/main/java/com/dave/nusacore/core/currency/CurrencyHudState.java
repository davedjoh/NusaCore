package com.dave.nusacore.core.currency;

/** What the server can honestly show about the viewer's Scrip balance in the sidebar. */
public enum CurrencyHudState {
    /** The viewer does not have the balance permission, so no Scrip row should be shown. */
    HIDDEN,
    /** The wallet database has not finished loading. */
    LOADING,
    /** The balance is available, including a genuine zero. */
    READY,
    /** The wallet database cannot answer this session. */
    UNAVAILABLE
}
