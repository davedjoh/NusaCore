package com.dave.nusacore.core.claim;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A read-only, committed view of the land beneath one player, shaped for the menu screen and the HUD chip.
 *
 * <p>Everything here comes from committed state or from the snapshot being built. Nothing is guessed: a value the
 * server cannot supply yet (claim expiry policy) stays {@code null}, and the screen renders a reserved slot instead
 * of inventing a date.
 *
 * <p>The trusted list is included only when the viewer may read it. Per claim policy, a trusted player receives
 * access, not management, and an owner-only list stays owner-only until a decision says otherwise; a viewer who is
 * neither owner nor administrator gets an empty list, never a truncated or redacted one that could be misread.
 */
public record ClaimMenuView(
        Status status,
        String owner,
        int chunkX,
        int chunkZ,
        long createdAtEpochSecond,
        Long expiresAtEpochSecond,
        List<TrustedEntry> trusted,
        Set<TrustedPermission> viewerScopes,
        int ownedClaimCount,
        boolean canManage,
        Set<MenuAction> allowedActions,
        String readinessReason) {

    public enum Status { UNKNOWN, WILDERNESS, OWN, OTHER, ADMIN }

    /** Most trusted players one snapshot carries; must match the payload bound so a snapshot can never fail to encode. */
    public static final int MAX_TRUSTED = 32;

    /** A display label and the stable identity used for untrust, even when the label is a shortened UUID. */
    public record TrustedEntry(String name, Set<TrustedPermission> scopes, boolean online, UUID playerId) {
        /** Longest name the screen has room for; the renderer clips with an ellipsis, the payload stays bounded. */
        public static final int MAX_NAME = 32;

        public TrustedEntry {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(scopes, "scopes");
            Objects.requireNonNull(playerId, "playerId");
            if (name.isBlank()) throw new IllegalArgumentException("Trusted name is blank");
            if (name.length() > MAX_NAME) throw new IllegalArgumentException("Trusted name exceeds " + MAX_NAME);
            scopes = Set.copyOf(scopes);
        }
    }

    public ClaimMenuView {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(trusted, "trusted");
        Objects.requireNonNull(viewerScopes, "viewerScopes");
        Objects.requireNonNull(allowedActions, "allowedActions");
        Objects.requireNonNull(readinessReason, "readinessReason");
        if (owner.length() > 64) throw new IllegalArgumentException("Owner label exceeds 64 characters");
        if (readinessReason.length() > 128) throw new IllegalArgumentException("Readiness key exceeds 128 characters");
        if (ownedClaimCount < 0) throw new IllegalArgumentException("Negative claim count");
        if (expiresAtEpochSecond != null && createdAtEpochSecond <= 0) {
            throw new IllegalArgumentException("An expiry needs a creation time");
        }
        trusted = List.copyOf(trusted);
        viewerScopes = Set.copyOf(viewerScopes);
        allowedActions = Set.copyOf(allowedActions);
    }

    /** The empty view used before the server has answered. */
    public static ClaimMenuView unknown(int chunkX, int chunkZ) {
        return unknown(chunkX, chunkZ, "");
    }

    public static ClaimMenuView unknown(int chunkX, int chunkZ, String reason) {
        return new ClaimMenuView(Status.UNKNOWN, "", chunkX, chunkZ, 0L, null, List.of(), Set.of(), 0, false,
                Set.of(), reason);
    }

    /** The access the viewer holds on this claim, used for the "Dipercaya" column. */
    public static Set<TrustedPermission> scopesOf(Claim claim, UUID viewer) {
        if (claim == null || viewer == null) return Set.of();
        return claim.trustedPermissions(viewer);
    }

    /** Empty when the viewer may not read the list, sorted by name otherwise. */
    public static List<TrustedEntry> trustedFor(Claim claim, Status status, UUID viewer, NameResolver names) {
        return trustedFor(claim, status, viewer, names, false);
    }

    public static List<TrustedEntry> trustedFor(Claim claim, Status status, UUID viewer, NameResolver names,
            boolean administrator) {
        if (claim == null || status == Status.WILDERNESS || status == Status.UNKNOWN) return List.of();
        boolean readable = administrator || claim.owner() instanceof ClaimOwner.Player owner
                && owner.uuid().equals(viewer);
        if (!readable) return List.of();
        List<TrustedEntry> entries = new ArrayList<>();
        for (var entry : claim.trustedSorted().entrySet()) {
            entries.add(new TrustedEntry(shorten(names.nameOf(entry.getKey())), entry.getValue(),
                    names.isOnline(entry.getKey()), entry.getKey()));
        }
        entries.sort(Comparator.comparing(TrustedEntry::name, String.CASE_INSENSITIVE_ORDER));
        if (entries.size() > MAX_TRUSTED) {
            // the wire caps the list; send a stable prefix rather than failing the whole snapshot
            return List.copyOf(entries.subList(0, MAX_TRUSTED));
        }
        return entries;
    }

    /** Status alone can establish ownership, never administrator permission. Prefer the instance method. */
    public static boolean canReadTrusted(Status status) {
        return status == Status.OWN;
    }

    /** ADMIN describes the land, not the viewer's credentials. */
    public boolean canReadTrusted() {
        return status == Status.OWN || allowedActions.contains(MenuAction.REMOVE_ADMIN);
    }

    /** Names for the trusted list, resolved without blocking the server thread. */
    public interface NameResolver {
        String nameOf(UUID player);
        boolean isOnline(UUID player);

        /** A resolver for tests and for snapshots where the names do not matter. */
        static NameResolver rawUuids() {
            return new NameResolver() {
                @Override public String nameOf(UUID player) { return player.toString(); }
                @Override public boolean isOnline(UUID player) { return false; }
            };
        }
    }

    private static String shorten(String name) {
        if (name == null || name.isBlank()) return "?";
        String trimmed = name.trim();
        if (trimmed.length() <= TrustedEntry.MAX_NAME) return trimmed;
        return trimmed.substring(0, TrustedEntry.MAX_NAME - 1) + "\u2026";
    }

    /** The chunk this view describes, in a form the screen can compare against the player's live position. */
    public String coordinates() {
        return String.format(Locale.ROOT, "%d, %d", chunkX, chunkZ);
    }
}
