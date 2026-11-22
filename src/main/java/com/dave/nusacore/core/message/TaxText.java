package com.dave.nusacore.core.message;

import com.dave.nusacore.core.tax.TaxInvoice;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxResult;
import com.dave.nusacore.core.tax.TaxStatus;

import net.minecraft.network.chat.Component;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Renders a {@link TaxResult} and an invoice list as player-facing text.
 *
 * <p>Every status has exactly one sentence, so a command does not build its own wording and a new status cannot ship
 * without text. The rendering lives here rather than on the enum so the enum stays free of Minecraft types.
 */
public final class TaxText {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

    private TaxText() {
    }

    /** One line for a tax result. */
    public static Component of(TaxResult result) {
        String detail = result.detail() == null ? "" : result.detail();
        return switch (result.status()) {
            case ISSUED -> MessageText.component(Messages.TAX_ISSUED, result.amount());
            case PAID -> MessageText.component(Messages.TAX_PAID,
                    result.amount(),
                    result.invoice() == null ? 0L : result.invoice().outstanding(),
                    result.invoice() == null ? 0 : result.invoice().cycle());
            case SETTLED -> MessageText.component(Messages.TAX_SETTLED,
                    result.amount(),
                    result.invoice() == null ? 0 : result.invoice().cycle());
            case AUTODEBIT_ENABLED -> MessageText.component(Messages.TAX_AUTODEBIT_ON, kindName(result));
            case AUTODEBIT_DISABLED -> MessageText.component(Messages.TAX_AUTODEBIT_OFF, kindName(result));
            case AUTODEBIT_RAN -> MessageText.component(Messages.TAX_AUTODEBIT_RAN, result.amount());
            case ALREADY_ISSUED -> MessageText.component(Messages.TAX_NOTHING_ISSUED);
            case ALREADY_PAID -> MessageText.component(Messages.TAX_ALREADY_PAID);
            case UNKNOWN_INVOICE -> MessageText.component(Messages.TAX_UNKNOWN_INVOICE);
            case INSUFFICIENT_FUNDS -> MessageText.component(Messages.TAX_INSUFFICIENT_FUNDS,
                    result.invoice() == null ? 0L : result.invoice().outstanding());
            case NOT_PAYER -> MessageText.component(Messages.TAX_NOT_PAYER);
            case NOT_CONFIGURED -> MessageText.component(Messages.TAX_NOT_CONFIGURED);
            case NOT_READY -> MessageText.component("unavailable".equals(detail)
                    ? Messages.TAX_STORAGE_UNAVAILABLE : Messages.TAX_STORAGE_LOADING);
            case STORAGE_ERROR -> MessageText.component(Messages.TAX_STORAGE_ERROR);
            case AMOUNT_INVALID -> MessageText.component(Messages.TAX_AMOUNT_INVALID);
        };
    }

    /** One line for one invoice in a list. */
    public static Component entry(int index, TaxInvoice invoice, TaxStatus status) {
        return MessageText.component(Messages.TAX_ENTRY,
                index,
                kindLabel(invoice.kind()),
                invoice.outstanding(),
                statusLabel(status),
                DAY.format(invoice.dueAt()));
    }

    /** The list header. */
    public static Component summary(long arrears, boolean anySuspended) {
        return MessageText.component(Messages.TAX_SUMMARY, arrears,
                anySuspended ? MessageText.resolve(Messages.TAX_SUSPENDED) : "");
    }

    /** The empty list. */
    public static Component none() {
        return MessageText.component(Messages.TAX_NONE);
    }

    /** A player-facing name for a kind. */
    public static String kindLabel(TaxKind kind) {
        return kind == TaxKind.ASSET ? "claim" : "clan";
    }

    /** A player-facing name for a status. */
    public static String statusLabel(TaxStatus status) {
        return switch (status) {
            case PENDING -> "not due yet";
            case PAST_DUE -> "past due";
            case OVERDUE -> "overdue";
            case PAID -> "paid";
        };
    }

    private static String kindName(TaxResult result) {
        if (result.detail() != null && !result.detail().isEmpty()) {
            try {
                return kindLabel(TaxKind.valueOf(result.detail()));
            } catch (IllegalArgumentException unknown) {
                return result.detail().toLowerCase(java.util.Locale.ROOT);
            }
        }
        return result.invoice() == null ? "this" : kindLabel(result.invoice().kind());
    }
}
