package com.dave.nusacore.core.claim;

import com.dave.nusacore.core.message.ClaimMenuText;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * The land summary used by the sidebar: the same answer the menu gives, reduced to bounded status and detail text.
 *
 * <p>Pure on purpose. It receives the committed claim, never storage or a permission provider, so the chip and the
 * menu cannot disagree about who owns the chunk the player is standing in, and a test can cover every status without
 * a server.
 */
public final class LandHudView {

    /** The status and detail the sidebar shows, plus the status the client maps to a colour. */
    public record Chip(ClaimMenuView.Status status, String detail, int ownedClaimCount) {
        /** Longest detail the wire allows; the renderer clips rather than the payload growing. */
        public static final int MAX_DETAIL = 64;

        public Chip {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(detail, "detail");
            if (detail.length() > MAX_DETAIL) throw new IllegalArgumentException("Chip detail exceeds " + MAX_DETAIL);
            if (ownedClaimCount < 0) throw new IllegalArgumentException("Negative claim count");
        }

        /** Land storage is still loading. */
        public static Chip waiting() {
            return new Chip(ClaimMenuView.Status.UNKNOWN, ClaimMenuText.HUD_WAITING, 0);
        }

        public static Chip unavailable() {
            return new Chip(ClaimMenuView.Status.UNKNOWN, ClaimMenuText.SIDEBAR_LAND_UNAVAILABLE, 0);
        }
    }

    private LandHudView() { }

    /**
     * Builds a chip for one player standing in one chunk.
     *
     * @param ready whether the committed claim set has loaded; false yields the waiting chip, never "unclaimed"
     * @param claim the claim covering the chunk, or {@code null} for wilderness
     * @param viewer the player the chip is for
     * @param ownedClaimCount how many chunks the viewer owns, for the allowance line
     */
    public static Chip chip(boolean ready, Claim claim, UUID viewer, int ownedClaimCount) {
        if (!ready) return Chip.waiting();
        if (claim == null) {
            return new Chip(ClaimMenuView.Status.WILDERNESS, ClaimMenuText.HUD_WILDERNESS, ownedClaimCount);
        }
        if (claim.owner() instanceof ClaimOwner.Player owner) {
            if (owner.uuid().equals(viewer)) {
                return new Chip(ClaimMenuView.Status.OWN, ownDetail(claim.trustedSize()), ownedClaimCount);
            }
            return new Chip(ClaimMenuView.Status.OTHER, otherDetail(claim.trustedPermissions(viewer)),
                    ownedClaimCount);
        }
        return new Chip(ClaimMenuView.Status.ADMIN, ClaimMenuText.HUD_ADMIN, ownedClaimCount);
    }

    private static String ownDetail(int trustedCount) {
        if (trustedCount == 0) return ClaimMenuText.HUD_NONE_TRUSTED;
        return ClaimMenuText.HUD_TRUSTED_COUNT.formatted(trustedCount);
    }

    private static String otherDetail(Set<TrustedPermission> scopes) {
        if (scopes.isEmpty()) return ClaimMenuText.HINT_NOT_TRUSTED;
        StringBuilder text = new StringBuilder(ClaimMenuText.HUD_ACCESS_A);
        boolean first = true;
        for (TrustedPermission scope : TrustedPermission.values()) {
            if (!scopes.contains(scope)) continue;
            if (!first) text.append(", ");
            text.append(scope.token());
            first = false;
        }
        return text.toString();
    }
}
