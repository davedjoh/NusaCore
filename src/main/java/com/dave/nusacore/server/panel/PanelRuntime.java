package com.dave.nusacore.server.panel;

import com.dave.nusacore.core.claim.Claim;
import com.dave.nusacore.core.claim.ClaimKey;
import com.dave.nusacore.core.claim.ClaimResult;
import com.dave.nusacore.core.claim.ClaimService;
import com.dave.nusacore.core.guild.Guild;
import com.dave.nusacore.core.guild.GuildConfig;
import com.dave.nusacore.core.guild.GuildRequest;
import com.dave.nusacore.core.guild.GuildResult;
import com.dave.nusacore.core.guild.GuildRole;
import com.dave.nusacore.core.guild.GuildService;
import com.dave.nusacore.core.message.Messages;
import com.dave.nusacore.core.message.PanelText;
import com.dave.nusacore.core.panel.PanelAction;
import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.panel.PickerEntry;
import com.dave.nusacore.core.panel.PlayerDirectory;
import com.dave.nusacore.core.permission.PermissionNodes;
import com.dave.nusacore.core.quest.QuestDefinition;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.core.quest.QuestProgress;
import com.dave.nusacore.core.quest.QuestRequest;
import com.dave.nusacore.core.quest.QuestResult;
import com.dave.nusacore.core.quest.QuestService;
import com.dave.nusacore.core.tax.TaxInvoice;
import com.dave.nusacore.core.tax.TaxKind;
import com.dave.nusacore.core.tax.TaxRequest;
import com.dave.nusacore.core.tax.TaxResult;
import com.dave.nusacore.core.tax.TaxService;
import com.dave.nusacore.core.tax.TaxStatus;
import com.dave.nusacore.network.PanelActionRequest;
import com.dave.nusacore.network.PanelActionResultPayload;
import com.dave.nusacore.network.PanelPayload;
import com.dave.nusacore.network.PanelProtocol;
import com.dave.nusacore.network.PanelRequest;
import com.dave.nusacore.server.storage.ClaimStorageLifecycle;
import com.dave.nusacore.server.claim.ClaimWandRuntime;
import com.dave.nusacore.server.claim.PlayerIdentityResolver;
import com.dave.nusacore.server.storage.GuildStorageLifecycle;
import com.dave.nusacore.server.storage.QuestStorageLifecycle;
import com.dave.nusacore.server.storage.TaxStorageLifecycle;

import com.mojang.authlib.GameProfile;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * The server half of the /menu pages: claims, quests, and guild. The claim page carries the tax summary as a strip.
 *
 * <p>One session per player, one page at a time. A player who switches page keeps the same menu id, so a result can
 * still be tied to the screen that asked for it, but the revision moves: a stale click against the old page is refused
 * rather than applied to whatever replaced it.
 *
 * <p>Every page is built from committed state and filtered by the viewer's own permissions. Nothing here decides a
 * price or a role; the guild and tax services do that inside their write transactions, and this class only asks.
 */
public final class PanelRuntime {
    /** How often an open page is refreshed. Quest progress moves as a player plays, so once a second. */
    private static final int REFRESH_INTERVAL_TICKS = 20;
    private static final long TRUST_LOOKUP_SECONDS = 10;

    /** What a bare "trust this player" grants: access to build, containers, and interactive blocks. */
    private static final java.util.Set<com.dave.nusacore.core.claim.TrustedPermission> CLAIM_TRUST_SCOPES =
            java.util.Set.of(com.dave.nusacore.core.claim.TrustedPermission.BUILD,
                    com.dave.nusacore.core.claim.TrustedPermission.CONTAINERS,
                    com.dave.nusacore.core.claim.TrustedPermission.USE);

    private static PanelRuntime instance;

    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Supplier<ClaimService> claimServices;
    private final Supplier<QuestService> questServices;
    private final Supplier<com.dave.nusacore.core.currency.CurrencyService> currencyServices;
    private final BiConsumer<ServerPlayer, CustomPacketPayload> packets;
    private long ticks;

    private static final class Session {
        private final long menuId;
        private PanelPage page;
        private long revision;
        private long lastRequestId;
        private boolean pending;

        private Session(long menuId) {
            this.menuId = menuId;
        }
    }

    PanelRuntime(Supplier<ClaimService> claimServices, BiConsumer<ServerPlayer, CustomPacketPayload> packets) {
        this(claimServices, () -> QuestStorageLifecycle.service().orElse(null),
                () -> com.dave.nusacore.server.storage.CurrencyStorageLifecycle.service().orElse(null), packets);
    }

    PanelRuntime(Supplier<ClaimService> claimServices, Supplier<QuestService> questServices,
            Supplier<com.dave.nusacore.core.currency.CurrencyService> currencyServices,
            BiConsumer<ServerPlayer, CustomPacketPayload> packets) {
        this.claimServices = claimServices;
        this.questServices = questServices;
        this.currencyServices = currencyServices;
        this.packets = packets;
    }

    public static void install() {
        PanelProtocol.register();
        PanelRuntime runtime = new PanelRuntime(() -> ClaimStorageLifecycle.claimService().orElse(null),
                ServerPlayNetworking::send);
        instance = runtime;
        runtime.register();
    }

    public static Optional<PanelRuntime> current() {
        return Optional.ofNullable(instance);
    }

    /** The claim menu owns the book id; panel pages never mint a second id for it. */
    public static void openFor(UUID player, long menuId) {
        PanelRuntime runtime = instance;
        if (runtime != null) runtime.open(player, menuId);
    }

    public static void closeFor(UUID player, long menuId) {
        PanelRuntime runtime = instance;
        if (runtime != null) runtime.close(player, menuId);
    }

    void open(UUID player, long menuId) {
        sessions.put(player, new Session(menuId));
    }

    void close(UUID player, long menuId) {
        Session session = sessions.get(player);
        if (session != null && session.menuId == menuId) sessions.remove(player);
    }

    private void register() {
        ServerPlayNetworking.registerGlobalReceiver(PanelRequest.TYPE,
                (payload, context) -> request(context.player(), payload));
        ServerPlayNetworking.registerGlobalReceiver(PanelActionRequest.TYPE,
                (payload, context) -> action(context.player(), payload));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> sessions.remove(handler.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> sessions.clear());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (++ticks % REFRESH_INTERVAL_TICKS != 0) return;
            for (UUID id : List.copyOf(sessions.keySet())) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player == null || !ServerPlayNetworking.canSend(player, PanelPayload.TYPE)) {
                    sessions.remove(id);
                } else {
                    Session session = sessions.get(id);
                    if (session != null && session.page != null) send(player, server, session);
                }
            }
        });
    }

    // ---------------------------------------------------------------------------------------------------------
    // Requests
    // ---------------------------------------------------------------------------------------------------------

    void request(ServerPlayer player, PanelRequest request) {
        Session session = sessions.get(player.getUUID());
        if (session == null || session.menuId != request.menuId()
                || request.protocolVersion() != PanelProtocol.PROTOCOL_VERSION) return;
        PanelPage page = PanelPage.of(request.page());
        if (!page.isPanel()) return;
        if (session.page != page) {
            session.page = page;
            session.revision++;
        }
        send(player, player.getServer(), session);
    }

    private void send(ServerPlayer player, MinecraftServer server, Session session) {
        PanelPayload payload = PermissionNodes.check(player, PermissionNodes.MENU_OPEN)
                ? snapshot(player, server, session) : denied(session, session.page);
        if (payload.readiness() != PanelPayload.DENIED) payload = payload.withPeople(people(player, server));
        packets.accept(player, payload);
    }

    /**
     * Who the picker may offer: everyone online now, then the identities seen most recently.
     *
     * <p>Built from the tick thread and from caches only — the online list from the player list, the rest from the
     * snapshot {@code IdentityStorageLifecycle} refreshes on join. An identity whose links have all been detached has
     * no address to fill in, so it is left out rather than offered as a name nobody can select.
     */
    private List<PickerEntry> people(ServerPlayer player, MinecraftServer server) {
        List<PickerEntry> online = new ArrayList<>();
        // A player who is disconnecting can reach here with no server left; an empty online half is the honest answer
        // then, and it keeps the picker from failing the page it is attached to.
        var playerList = server == null ? null : server.getPlayerList();
        if (playerList != null) {
            List<ServerPlayer> candidates = new ArrayList<>(playerList.getPlayers());
            candidates.sort(Comparator.comparing(candidate -> candidate.getGameProfile().getName(),
                    String.CASE_INSENSITIVE_ORDER));
            for (ServerPlayer candidate : candidates) {
                online.add(new PickerEntry(candidate.getGameProfile().getName(),
                        com.dave.nusacore.server.storage.IdentityStorageLifecycle.nusaidOf(candidate.getUUID())
                                .orElse(""),
                        candidate.getUUID(), true));
            }
        }
        List<PickerEntry> recent = new ArrayList<>();
        for (com.dave.nusacore.core.identity.PlayerIdentity identity
                : com.dave.nusacore.server.storage.IdentityStorageLifecycle.recentIdentities()) {
            if (identity.links().isEmpty()) continue;
            recent.add(new PickerEntry(identity.displayName(), identity.nusaid(),
                    identity.links().get(0).playerUuid(), false));
        }
        return PlayerDirectory.merge(online, recent, player.getUUID(), PanelPayload.MAX_PEOPLE);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Snapshot
    // ---------------------------------------------------------------------------------------------------------

    private PanelPayload snapshot(ServerPlayer player, MinecraftServer server, Session session) {
        return switch (session.page) {
            case CLAIMS -> claims(player, session);
            case GUILD -> guild(player, server, session);
            case QUEST -> quest(player, session);
            case CONTRACTS -> contracts(player, server, session);
            case TAX -> tax(player, session);
            case PROFILE -> profile(player, server, session);
            default -> new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                    (byte) session.page.ordinal(), PanelPayload.DENIED, PanelPayload.Guild.empty(),
                    PanelPayload.Quest.empty(), PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
        };
    }

    private PanelPayload claims(ServerPlayer player, Session session) {
        ClaimService service = claimServices.get();
        byte readiness = readiness(service != null, service != null && service.ready(),
                service != null && service.store().unavailable());
        List<PanelPayload.Claim> rows = new ArrayList<>();
        int freeBlocks = 0;
        long usedBlocks = 0L;
        long pricePerBlock = 0L;
        boolean canAdd = false;
        long arrears = 0L;
        boolean autodebit = false;
        int suspended = 0;
        if (service != null && service.ready()) {
            var allowance = service.allowance().orElse(null);
            if (allowance != null) {
                freeBlocks = (int) Math.min(Integer.MAX_VALUE, allowance.freeBlocks());
                pricePerBlock = allowance.pricePerBlock();
                canAdd = PermissionNodes.check(player, PermissionNodes.CLAIM_CREATE);
            }
            usedBlocks = service.claimedBlocks(player.getUUID());
            for (Claim claim : service.ownedClaims(player.getUUID())) {
                if (rows.size() >= PanelPayload.MAX_CLAIMS) break;
                ClaimKey key = claim.key();
                boolean claimSuspended = service.suspended(key);
                if (claimSuspended) suspended++;
                rows.add(new PanelPayload.Claim(key.dimension(), key.minX(), key.minZ(), key.maxX(), key.maxZ(),
                        claim.trustedSize(), arrearsOf(player.getUUID(), key), claimSuspended));
            }
        }
        TaxService tax = TaxStorageLifecycle.service().orElse(null);
        if (tax != null && tax.ready()) {
            arrears = tax.arrearsOf(player.getUUID(), tax.now());
            autodebit = tax.autodebit(player.getUUID(), TaxKind.ASSET);
        }
        return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                (byte) PanelPage.CLAIMS.ordinal(), readiness, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(),
                PanelPayload.Tax.empty(), new PanelPayload.Claims(freeBlocks, usedBlocks, pricePerBlock, canAdd,
                        arrears, autodebit, suspended, rows));
    }

    private PanelPayload profile(ServerPlayer player, MinecraftServer server, Session session) {
        if (!PermissionNodes.check(player, PermissionNodes.PROFILE_VIEW)) return denied(session, PanelPage.PROFILE);
        com.dave.nusacore.core.currency.CurrencyService currency =
                com.dave.nusacore.server.storage.CurrencyStorageLifecycle.service().orElse(null);
        ClaimService claims = ClaimStorageLifecycle.claimService().orElse(null);
        boolean claimsReady = claims != null && claims.ready();
        // The card carries a claim figure, so a page that renders before claims load would claim 0/0 blok.
        byte readiness = readiness(currency != null && claims != null,
                currency != null && currency.ready() && claimsReady,
                (currency != null && currency.unavailable()) || (claims != null && claims.store().unavailable()));
        long balance = currency != null && currency.ready()
                ? currency.balance(player.getUUID()).orElse(0L) : 0L;

        long claimedBlocks = 0L;
        int freeBlocks = 0;
        if (claimsReady) {
            claimedBlocks = claims.claimedBlocks(player.getUUID());
            freeBlocks = (int) Math.min(Integer.MAX_VALUE,
                    claims.allowance().map(allowance -> allowance.freeBlocks()).orElse(0L));
        }

        GuildService guilds = GuildStorageLifecycle.service().orElse(null);
        String ownGuild = guilds == null ? ""
                : guilds.guildOf(player.getUUID()).map(Guild::name).orElse("");
        List<PanelPayload.Payee> payees = new ArrayList<>();
        List<ServerPlayer> online = new ArrayList<>(server.getPlayerList().getPlayers());
        online.sort(Comparator.comparing(candidate -> candidate.getGameProfile().getName(),
                String.CASE_INSENSITIVE_ORDER));
        for (ServerPlayer candidate : online) {
            if (payees.size() >= PanelPayload.MAX_PAYEES) break;
            if (candidate.getUUID().equals(player.getUUID())) continue;
            payees.add(new PanelPayload.Payee(candidate.getGameProfile().getName(),
                    com.dave.nusacore.server.storage.IdentityStorageLifecycle.nusaidOf(candidate.getUUID())
                            .orElse(""),
                    guilds == null ? "" : guilds.guildOf(candidate.getUUID()).map(Guild::name).orElse(""),
                    candidate.getUUID()));
        }

        PanelPayload.Profile view = new PanelPayload.Profile(player.getGameProfile().getName(),
                com.dave.nusacore.server.storage.IdentityStorageLifecycle.nusaidOf(player.getUUID()).orElse(""),
                ownGuild, balance, claimedBlocks, freeBlocks,
                PermissionNodes.check(player, PermissionNodes.CURRENCY_PAY), payees);
        return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                (byte) PanelPage.PROFILE.ordinal(), readiness, PanelPayload.Guild.empty(),
                PanelPayload.Quest.empty(), PanelPayload.Tax.empty(), PanelPayload.Claims.empty(), view);
    }

    private PanelPayload guild(ServerPlayer player, MinecraftServer server, Session session) {
        if (!PermissionNodes.check(player, PermissionNodes.GUILD_INFO)) return denied(session, PanelPage.GUILD);
        GuildService service = GuildStorageLifecycle.service().orElse(null);
        byte readiness = readiness(service != null, service != null && service.ready(),
                service != null && service.unavailable());
        if (service == null || !service.ready()) {
            return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                    (byte) PanelPage.GUILD.ordinal(), readiness, PanelPayload.Guild.empty(),
                    PanelPayload.Quest.empty(), PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
        }
        GuildConfig config = service.config();
        long createPrice = config == null ? 0L : config.creationPrice().orElse(0L);
        boolean createEnabled = config != null && config.createEnabled();
        long renamePrice = config == null ? 0L : config.renamePrice().orElse(0L);
        long describePrice = config == null ? 0L : config.descriptionPrice().orElse(0L);
        int cap = config == null ? 0 : config.memberCap().orElse(0);

        Optional<Guild> own = service.guildOf(player.getUUID());
        List<PanelPayload.Summary> directory = new ArrayList<>();
        for (Guild listed : service.guilds()) {
            if (directory.size() >= PanelPayload.MAX_DIRECTORY) break;
            directory.add(new PanelPayload.Summary(listed.name(), listed.memberCount()));
        }
        long balance = balanceOf(player.getUUID());

        if (own.isEmpty()) {
            List<String> invites = new ArrayList<>();
            for (Guild invite : service.invitesOf(player.getUUID())) {
                if (invites.size() >= PanelPayload.MAX_INVITES) break;
                invites.add(invite.name());
            }
            PanelPayload.Guild view = new PanelPayload.Guild("", "", 0, cap, PanelPayload.Guild.ROLE_MEMBER, 0L,
                    List.of(), invites, directory, createPrice, createEnabled, renamePrice, describePrice, balance);
            return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                    (byte) PanelPage.GUILD.ordinal(), readiness, view, PanelPayload.Quest.empty(),
                    PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
        }

        Guild guild = own.get();
        List<PanelPayload.Member> members = new ArrayList<>();
        guild.membersInDisplayOrder().forEach((id, role) -> {
            if (members.size() >= PanelPayload.MAX_MEMBERS) return;
            members.add(new PanelPayload.Member(nameOf(server, id), online(server, id), id,
                    role == GuildRole.OWNER ? PanelPayload.Guild.ROLE_OWNER : PanelPayload.Guild.ROLE_MEMBER));
        });
        List<String> invites = new ArrayList<>();
        for (Guild invite : service.invitesOf(player.getUUID())) {
            if (invites.size() >= PanelPayload.MAX_INVITES) break;
            invites.add(invite.name());
        }
        byte role = guild.isOwner(player.getUUID()) ? PanelPayload.Guild.ROLE_OWNER : PanelPayload.Guild.ROLE_MEMBER;
        PanelPayload.Guild view = new PanelPayload.Guild(guild.name(), guild.description(), guild.memberCount(), cap,
                role, guild.createdAt().getEpochSecond(), members, invites, directory, createPrice, createEnabled,
                renamePrice, describePrice, balance);
        return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                (byte) PanelPage.GUILD.ordinal(), readiness, view, PanelPayload.Quest.empty(),
                PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
    }

    private PanelPayload quest(ServerPlayer player, Session session) {
        if (!PermissionNodes.check(player, PermissionNodes.QUEST_LIST)) return denied(session, PanelPage.QUEST);
        QuestService service = QuestStorageLifecycle.service().orElse(null);
        byte readiness = readiness(service != null, service != null && service.ready(),
                service != null && service.unavailable());
        if (service == null || !service.ready()) {
            return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                    (byte) PanelPage.QUEST.ordinal(), readiness, PanelPayload.Guild.empty(),
                    PanelPayload.Quest.empty(), PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
        }
        GuildService guilds = GuildStorageLifecycle.service().orElse(null);
        UUID guildId = guilds == null ? null
                : guilds.guildOf(player.getUUID()).map(Guild::id).orElse(null);

        List<PanelPayload.Row> daily = new ArrayList<>();
        List<PanelPayload.Row> normal = new ArrayList<>();
        Instant now = Instant.now();
        for (QuestDefinition definition : service.definitions()) {
            if (daily.size() + normal.size() >= PanelPayload.MAX_QUESTS) break;
            if (!definition.active()) continue;
            boolean guildScope = definition.guildScope();
            UUID owner = guildScope ? guildId : player.getUUID();
            QuestProgress progress = owner == null ? null
                    : service.progress(definition.id(), owner, definition.cycleAt(now));
            long counted = progress == null ? 0L : Math.min(progress.progress(), definition.target());
            PanelPayload.Row row = new PanelPayload.Row(clip(definition.title(), PanelPayload.MAX_NAME),
                    (byte) definition.scope().ordinal(), (byte) definition.objective().kind().ordinal(),
                    definition.target(), counted, PanelText.reward(definition.reward(), guildScope),
                    progress != null && progress.completedAt() != null, guildScope,
                    clip(PanelText.objective(definition.objective()), PanelPayload.MAX_HINT));
            if (definition.daily()) daily.add(row);
            else normal.add(row);
        }
        long points = service.playerPoints(player.getUUID());
        return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                (byte) PanelPage.QUEST.ordinal(), readiness, PanelPayload.Guild.empty(),
                new PanelPayload.Quest(points, daily, normal), PanelPayload.Tax.empty(),
                PanelPayload.Claims.empty());
    }

    private PanelPayload contracts(ServerPlayer player, MinecraftServer server, Session session) {
        if (!PermissionNodes.check(player, PermissionNodes.QUEST_LIST)) return denied(session, PanelPage.CONTRACTS);
        QuestService service = questServices.get();
        byte readiness = readiness(service != null, service != null && service.ready(),
                service != null && service.unavailable());
        if (service == null || !service.ready()) {
            return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                    (byte) PanelPage.CONTRACTS.ordinal(), readiness, PanelPayload.Guild.empty(),
                    PanelPayload.Quest.empty(), PanelPayload.Tax.empty(), PanelPayload.Claims.empty(),
                    PanelPayload.Profile.empty(), PanelPayload.Contracts.empty(), List.of());
        }
        com.dave.nusacore.core.currency.CurrencyService currency = currencyServices.get();
        boolean walletReady = currency != null && currency.ready();
        long balance = walletReady ? currency.balance(player.getUUID()).orElse(0L) : 0L;

        UUID viewer = player.getUUID();
        Instant now = Instant.now();
        List<PanelPayload.Contract> open = new ArrayList<>();
        List<PanelPayload.Contract> taken = new ArrayList<>();
        List<PanelPayload.Contract> published = new ArrayList<>();
        for (QuestDefinition definition : service.contracts()) {
            if (!definition.active()) continue;
            String hint = clip(PanelText.objective(definition.objective()), PanelPayload.MAX_HINT);
            if (definition.open() && !viewer.equals(definition.publisherId())
                    && open.size() < PanelPayload.MAX_CONTRACTS) {
                open.add(contractRow(definition, hint, 0L, nameOf(server, definition.publisherId()), false));
            }
            if (viewer.equals(definition.takenBy()) && taken.size() < PanelPayload.MAX_CONTRACTS) {
                QuestProgress progress = service.progress(definition.id(), viewer, definition.cycleAt(now));
                if (progress.completedAt() == null) {
                    taken.add(contractRow(definition, hint, Math.min(progress.progress(), definition.target()),
                            nameOf(server, definition.publisherId()), true));
                }
            }
            if (viewer.equals(definition.publisherId()) && published.size() < PanelPayload.MAX_CONTRACTS) {
                UUID taker = definition.takenBy();
                boolean finished = taker != null
                        && service.progress(definition.id(), taker, definition.cycleAt(now)).completedAt() != null;
                if (!finished) {
                    published.add(contractRow(definition, hint, 0L, taker == null ? "" : nameOf(server, taker),
                            taker != null));
                }
            }
        }
        PanelPayload.Contracts view = new PanelPayload.Contracts(balance, walletReady,
                PermissionNodes.check(player, PermissionNodes.QUEST_TAKE),
                PermissionNodes.check(player, PermissionNodes.QUEST_PUBLISH),
                PermissionNodes.check(player, PermissionNodes.QUEST_CANCEL),
                open, taken, published);
        return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                (byte) PanelPage.CONTRACTS.ordinal(), readiness, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(),
                PanelPayload.Tax.empty(), PanelPayload.Claims.empty(), PanelPayload.Profile.empty(), view, List.of());
    }

    private static PanelPayload.Contract contractRow(QuestDefinition definition, String hint, long progress,
            String person, boolean taken) {
        return new PanelPayload.Contract(clip(definition.title(), PanelPayload.MAX_NAME), hint, definition.target(),
                Math.min(progress, definition.target()), definition.escrow(), clip(person, PanelPayload.MAX_NAME),
                taken);
    }

    private PanelPayload tax(ServerPlayer player, Session session) {
        if (!PermissionNodes.check(player, PermissionNodes.TAX_VIEW)) return denied(session, PanelPage.TAX);
        TaxService service = TaxStorageLifecycle.service().orElse(null);
        byte readiness = readiness(service != null, service != null && service.ready(),
                service != null && service.unavailable());
        if (service == null || !service.ready()) {
            return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                    (byte) PanelPage.TAX.ordinal(), readiness, PanelPayload.Guild.empty(),
                    PanelPayload.Quest.empty(), PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
        }
        Instant now = service.now();
        List<TaxInvoice> open = new ArrayList<>();
        for (TaxInvoice invoice : service.invoicesOf(player.getUUID())) {
            if (invoice.settled()) continue;
            open.add(invoice);
        }
        open.sort(Comparator.comparing(TaxInvoice::dueAt));
        List<PanelPayload.Invoice> rows = new ArrayList<>();
        for (TaxInvoice invoice : open) {
            if (rows.size() >= PanelPayload.MAX_INVOICES) break;
            TaxStatus status = invoice.statusAt(now);
            boolean overdue = status.arrears();
            rows.add(new PanelPayload.Invoice((byte) invoice.kind().ordinal(),
                    PanelText.invoiceLabel(invoice.kind(), invoice.objectKey()), invoice.outstanding(),
                    invoice.dueAt().getEpochSecond(), overdue));
        }
        int suspended = suspendedClaims(player.getUUID(), service, now);
        PanelPayload.Tax view = new PanelPayload.Tax(service.arrearsOf(player.getUUID(), now),
                service.autodebit(player.getUUID(), TaxKind.ASSET), suspended, rows);
        return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision,
                (byte) PanelPage.TAX.ordinal(), readiness, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(),
                view, PanelPayload.Claims.empty());
    }

    // ---------------------------------------------------------------------------------------------------------
    // Actions
    // ---------------------------------------------------------------------------------------------------------

    void action(ServerPlayer player, PanelActionRequest request) {
        Session session = sessions.get(player.getUUID());
        if (session == null || session.menuId != request.menuId() || session.page == null
                || request.requestId() <= session.lastRequestId) return;
        if (!PermissionNodes.check(player, PermissionNodes.MENU_OPEN)) {
            reply(player, session, request, PanelText.claimKey("no_permission"), false, true);
            send(player, player.getServer(), session);
            return;
        }
        PanelAction action = request.actionKind();
        if (!request.valid() || !action.belongsTo(session.page)) {
            reply(player, session, request, PanelActionResultPayload.INVALID_REQUEST, false, true);
            return;
        }
        if (request.revision() != session.revision) {
            reply(player, session, request, PanelActionResultPayload.STALE_MENU, false, true);
            send(player, player.getServer(), session);
            return;
        }
        session.lastRequestId = request.requestId();
        if (session.pending) {
            reply(player, session, request, PanelActionResultPayload.PENDING, false, true);
            return;
        }
        session.pending = true;

        if (action.isClaim()) {
            runClaim(player, session, request, action);
        } else if (action == PanelAction.PAY_SEND) {
            runPay(player, session, request);
        } else if (action.isTax()) {
            runTax(player, session, request, action);
        } else if (action.isQuest()) {
            runQuest(player, session, request, action);
        } else {
            runGuild(player, session, request, action);
        }
    }

    /**
     * The claim page's actions: hand out a wand, release a claim, change its trust list.
     *
     * <p>A claim target is {@code dimension|minX|minZ|maxX|maxZ}, with the player name appended for trust. The key is
     * re-read from the committed cache before anything changes, so a stale row can never act on a claim that moved.
     */
    private void runClaim(ServerPlayer player, Session session, PanelActionRequest request, PanelAction action) {
        if (action == PanelAction.CLAIM_NEW) {
            giveWand(player, session, request);
            return;
        }
        boolean release = action == PanelAction.CLAIM_RELEASE;
        if (!PermissionNodes.check(player, release ? PermissionNodes.CLAIM_UNCLAIM : PermissionNodes.CLAIM_TRUST)) {
            finish(player, session, request, PanelText.claimKey("no_permission"), false, true);
            return;
        }
        ClaimService service = claimServices.get();
        if (service == null || service.store().unavailable()) {
            finish(player, session, request, PanelText.claimKey("unavailable"), false, true);
            return;
        }
        if (!service.ready()) {
            finish(player, session, request, PanelText.claimKey("not_ready"), false, true);
            return;
        }
        String[] parts = request.target().split("\\|", -1);
        if (parts.length != (release ? 5 : 6) || (!release && parts[5].isBlank())) {
            finish(player, session, request, PanelActionResultPayload.INVALID_REQUEST, false, true);
            return;
        }
        ClaimKey key;
        try {
            key = new ClaimKey(parts[0], Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
        } catch (IllegalArgumentException invalid) {
            finish(player, session, request, PanelText.claimKey("unknown_claim"), false, true);
            return;
        }
        if (release) {
            service.unclaimExact(player.getUUID(), key).whenComplete((result, failure) ->
                    onServer(player, () -> finish(player, session, request, claimOutcome(result, failure),
                            failure == null && result != null && result.ok(), true, result == null ? new String[0]
                                    : Arrays.stream(result.arguments()).map(String::valueOf).toArray(String[]::new))));
            return;
        }

        String name = parts[5].trim();
        if (name.length() > 36) {
            finish(player, session, request, PanelActionResultPayload.INVALID_REQUEST, false, true);
            return;
        }
        PlayerIdentityResolver.resolve(player.getServer(), name).orTimeout(TRUST_LOOKUP_SECONDS, TimeUnit.SECONDS)
                .whenComplete((found, failure) ->
                onServer(player, () -> {
                    if (sessions.get(player.getUUID()) != session || player.hasDisconnected()) return;
                    if (session.revision != request.revision()) {
                        finish(player, session, request, PanelActionResultPayload.STALE_MENU, false, true);
                        return;
                    }
                    if (!PermissionNodes.check(player, PermissionNodes.MENU_OPEN)
                            || !PermissionNodes.check(player, PermissionNodes.CLAIM_TRUST)) {
                        finish(player, session, request, PanelText.claimKey("no_permission"), false, true);
                        return;
                    }
                    if (failure instanceof TimeoutException) {
                        finish(player, session, request, PanelText.claimKey("lookup_timeout"), false, true, name);
                        return;
                    }
                    if (failure != null || found == null || found.isEmpty()) {
                        finish(player, session, request, PanelText.claimKey("target_not_found"), false, true, name);
                        return;
                    }
                    if (service.claimAt(key).filter(claim -> claim.key().equals(key)).isEmpty()) {
                        finish(player, session, request, PanelText.claimKey("unknown_claim"), false, true);
                        return;
                    }
                    UUID target = found.get();
                    var result = action == PanelAction.CLAIM_TRUST
                            ? service.trust(player.getUUID(), key, target, CLAIM_TRUST_SCOPES)
                            : service.untrust(player.getUUID(), key, target);
                    result.whenComplete((outcome, error) -> onServer(player, () -> finish(player, session, request,
                            claimOutcome(outcome, error), error == null && outcome != null && outcome.ok(), true, name)));
                }));
    }

    private void giveWand(ServerPlayer player, Session session, PanelActionRequest request) {
        if (!PermissionNodes.check(player, PermissionNodes.CLAIM_CREATE)) {
            finish(player, session, request, PanelText.claimKey("no_permission"), false, true);
            return;
        }
        ClaimService service = claimServices.get();
        if (service == null || service.store().unavailable()) {
            finish(player, session, request, PanelText.claimKey("unavailable"), false, true);
            return;
        }
        if (!service.ready()) {
            finish(player, session, request, PanelText.claimKey("not_ready"), false, true);
            return;
        }
        if (service.allowance().isEmpty()) {
            finish(player, session, request, PanelText.claimKey("not_configured"), false, true);
            return;
        }
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (com.dave.nusacore.item.ClaimWandData.isWand(player.getInventory().getItem(slot))) {
                finish(player, session, request, PanelText.claimKey("wand_held"), false, true);
                return;
            }
        }
        var wand = ClaimWandRuntime.issue(service, player.getUUID());
        if (!player.getInventory().add(wand)) player.drop(wand, false);
        finish(player, session, request, PanelText.claimKey("wand_given"), true, true);
    }

    /** One claim result as a panel sentence, so the page never shows an English chat key. */
    private static String claimOutcome(ClaimResult result, Throwable failure) {
        if (failure != null || result == null) return PanelText.claimKey("storage_error");
        if (result.ok()) {
            return switch (result.messageKey()) {
                case Messages.CLAIM_TRUST_ADDED -> PanelText.claimKey("trusted");
                case Messages.CLAIM_TRUST_REMOVED -> PanelText.claimKey("untrusted");
                default -> PanelText.claimKey("released");
            };
        }
        return switch (result.messageKey()) {
            case Messages.CLAIM_NOT_OWNER -> PanelText.claimKey("not_owner");
            case Messages.CLAIM_NOT_CLAIMED -> PanelText.claimKey("unknown_claim");
            case Messages.CLAIM_UNCLAIM_ARREARS -> PanelText.claimKey("arrears");
            case Messages.CLAIM_STORAGE_NOT_READY -> PanelText.claimKey("not_ready");
            case Messages.CLAIM_STORAGE_UNAVAILABLE -> PanelText.claimKey("unavailable");
            case Messages.CLAIM_SUSPENDED, Messages.CLAIM_TRUST_ALREADY, Messages.CLAIM_TRUST_SELF,
                    Messages.CLAIM_TRUST_NOT_FOUND -> result.messageKey();
            default -> PanelText.claimKey("storage_error");
        };
    }

    private void onServer(ServerPlayer player, Runnable task) {
        MinecraftServer server = player.getServer();
        if (server == null) return;
        server.execute(task);
    }

    /**
     * A payment started on the profile page. The form sends {@code name|playerId|amount}; the balance, the receiver's
     * existence and the permission are all re-read here, because the page that drew the button may be a second old.
     */
    private void runPay(ServerPlayer player, Session session, PanelActionRequest request) {
        if (!PermissionNodes.check(player, PermissionNodes.CURRENCY_PAY)) {
            finish(player, session, request, PanelText.payKey("no_permission"), false, true);
            return;
        }
        String[] parts = request.target().split("\\|", -1);
        if (parts.length != 3) {
            finish(player, session, request, PanelText.payKey("invalid"), false, true);
            return;
        }
        long amount;
        UUID receiver;
        try {
            amount = Long.parseLong(parts[2].trim());
            receiver = UUID.fromString(parts[1]);
        } catch (IllegalArgumentException bad) {
            finish(player, session, request, PanelText.payKey("invalid"), false, true);
            return;
        }
        if (amount < 1) {
            finish(player, session, request, PanelText.payKey("invalid"), false, true);
            return;
        }
        MinecraftServer server = player.getServer();
        ServerPlayer target = server == null ? null : server.getPlayerList().getPlayer(receiver);
        if (target == null) {
            finish(player, session, request, PanelText.payKey("offline"), false, true);
            return;
        }
        if (receiver.equals(player.getUUID())) {
            finish(player, session, request, PanelText.payKey("self"), false, true);
            return;
        }
        com.dave.nusacore.core.currency.CurrencyService currency =
                com.dave.nusacore.server.storage.CurrencyStorageLifecycle.service().orElse(null);
        if (currency == null || !currency.ready()) {
            finish(player, session, request, PanelText.payKey("not_ready"), false, true);
            return;
        }
        String name = target.getGameProfile().getName();
        // One random id per click. A panel request is already deduplicated by requestId before it reaches here, so a
        // key derived from the session would add no protection and could collide with a previous server run's ledger.
        currency.transfer(UUID.randomUUID(), player.getUUID(), receiver, amount)
                .whenComplete((result, failure) -> onServer(player,
                        () -> reportPay(player, session, request, name, amount, result, failure)));
    }

    private void reportPay(ServerPlayer player, Session session, PanelActionRequest request, String name, long amount,
            com.dave.nusacore.core.storage.StorageResult<
                    com.dave.nusacore.core.currency.CurrencyTransferResult> result, Throwable failure) {
        if (failure != null || result == null || result.failed()) {
            finish(player, session, request, PanelText.payKey("storage_error"), false, true);
            return;
        }
        var transfer = result.valueOrNull();
        switch (transfer.status()) {
            case APPLIED, REPLAYED -> {
                finish(player, session, request, PanelText.payKey("sent"), true, true,
                        String.valueOf(amount), name, String.valueOf(transfer.fromBalanceAfter()));
                MinecraftServer server = player.getServer();
                ServerPlayer receiver = server == null ? null
                        : server.getPlayerList().getPlayer(transfer.toPlayerId());
                if (receiver != null) {
                    receiver.sendSystemMessage(com.dave.nusacore.core.message.MessageText.component(
                            com.dave.nusacore.core.message.Messages.CURRENCY_PAY_RECEIVED,
                            amount, player.getGameProfile().getName(), transfer.toBalanceAfter()));
                }
            }
            case INSUFFICIENT_FUNDS -> finish(player, session, request, PanelText.payKey("not_enough"), false,
                    true, String.valueOf(amount), String.valueOf(transfer.fromBalanceBefore()));
            case OVERFLOW -> finish(player, session, request, PanelText.payKey("overflow"), false, true);
            case IDEMPOTENCY_CONFLICT -> finish(player, session, request, PanelText.payKey("conflict"), false, true);
        }
    }

    private void runGuild(ServerPlayer player, Session session, PanelActionRequest request, PanelAction action) {
        GuildService service = GuildStorageLifecycle.service().orElse(null);
        if (service == null) {
            finish(player, session, request, PanelText.guildKey(GuildResult.Status.STORAGE_ERROR), false, true);
            return;
        }
        String node = guildNode(action);
        if (node == null || !PermissionNodes.check(player, node)) {
            finish(player, session, request, PanelText.guildKey(GuildResult.Status.NOT_OWNER), false, true);
            return;
        }
        UUID actor = player.getUUID();
        String target = request.target();

        // Actions that name a player resolve the name to an id on the server thread; the command does the same.
        if (action == PanelAction.GUILD_INVITE || action == PanelAction.GUILD_KICK
                || action == PanelAction.GUILD_TRANSFER) {
            var resolved = com.dave.nusacore.server.claim.PlayerIdentityResolver.resolve(player.getServer(), target);
            resolved.whenComplete((found, failure) -> {
                var server = player.getServer();
                if (server == null) return;
                server.execute(() -> {
                    if (failure != null || found == null || found.isEmpty()) {
                        finish(player, session, request, PanelText.guildKey(GuildResult.Status.TARGET_NOT_MEMBER),
                                false, true);
                        return;
                    }
                    applyGuild(player, session, request, service, guildRequest(action, actor, found.get(), target), target);
                });
            });
            return;
        }
        if (action == PanelAction.GUILD_ACCEPT) {
            Optional<Guild> invited = service.guildByName(target);
            if (invited.isEmpty()) {
                finish(player, session, request, PanelText.guildKey(GuildResult.Status.NO_INVITE), false, true);
                return;
            }
            applyGuild(player, session, request, service, new GuildRequest.Accept(actor, invited.get().id()), target);
            return;
        }
        applyGuild(player, session, request, service, guildRequest(action, actor, null, target), target);
    }

    private GuildRequest guildRequest(PanelAction action, UUID actor, UUID target, String text) {
        return switch (action) {
            case GUILD_CREATE -> new GuildRequest.Create(actor, text, UUID.randomUUID(), UUID.randomUUID());
            case GUILD_RENAME -> new GuildRequest.Rename(actor, text, UUID.randomUUID());
            case GUILD_DESCRIBE -> new GuildRequest.Describe(actor, text, UUID.randomUUID());
            case GUILD_DISBAND -> new GuildRequest.Disband(actor, UUID.randomUUID());
            case GUILD_LEAVE -> new GuildRequest.Leave(actor);
            case GUILD_INVITE -> new GuildRequest.Invite(actor, target);
            case GUILD_KICK -> new GuildRequest.Kick(actor, target);
            case GUILD_TRANSFER -> new GuildRequest.Transfer(actor, target);
            default -> throw new IllegalArgumentException("Not a guild action: " + action);
        };
    }

    private void applyGuild(ServerPlayer player, Session session, PanelActionRequest request, GuildService service,
            GuildRequest guildRequest, String targetName) {
        service.apply(guildRequest).whenComplete((result, failure) -> {
            MinecraftServer server = player.getServer();
            if (server == null) return;
            server.execute(() -> {
                if (failure != null || result == null) {
                    finish(player, session, request, PanelText.guildKey(GuildResult.Status.STORAGE_ERROR), false, true);
                    return;
                }
                String key = PanelText.guildKey(result.status());
                boolean success = result.changed();
                String[] arguments = guildArguments(result, guildRequest, targetName);
                finish(player, session, request, key, success, true, arguments);
            });
        });
    }

    private String[] guildArguments(GuildResult result, GuildRequest request, String targetName) {
        // Each sentence names what the player recognises: the guild, the amount, or the target they typed.
        return switch (result.status()) {
            case CREATED, RENAMED -> new String[]{value(result, request), String.valueOf(result.amount())};
            case DESCRIPTION_CHANGED, DISBANDED -> new String[]{String.valueOf(result.amount())};
            case INVITED, KICKED, OWNERSHIP_TRANSFERRED, JOINED, DECLINED ->
                    new String[]{targetName != null && !targetName.isBlank() ? targetName : value(result, request)};
            case NAME_TAKEN, TARGET_NOT_MEMBER -> new String[]{value(result, request)};
            default -> new String[0];
        };
    }

    private String value(GuildResult result, GuildRequest request) {
        if (result.detail() != null && !result.detail().isBlank()) return result.detail();
        if (result.guild() != null) return result.guild().name();
        if (request instanceof GuildRequest.Invite invite) return invite.target().toString();
        if (request instanceof GuildRequest.Kick kick) return kick.target().toString();
        if (request instanceof GuildRequest.Transfer transfer) return transfer.target().toString();
        if (request instanceof GuildRequest.Create create) return create.name();
        if (request instanceof GuildRequest.Rename rename) return rename.name();
        return "";
    }

    // ---------------------------------------------------------------------------------------------------------
    // Contract actions
    // ---------------------------------------------------------------------------------------------------------

    /**
     * Take, release, cancel, or publish. Every rule is re-read inside the quest repository; this method only parses
     * the request, refuses a title that would be a guess, and chooses the node the command checks.
     */
    private void runQuest(ServerPlayer player, Session session, PanelActionRequest request, PanelAction action) {
        String node = switch (action) {
            case QUEST_TAKE, QUEST_RELEASE -> PermissionNodes.QUEST_TAKE;
            case QUEST_CANCEL -> PermissionNodes.QUEST_CANCEL;
            case QUEST_PUBLISH -> PermissionNodes.QUEST_PUBLISH;
            default -> null;
        };
        if (node == null || !PermissionNodes.check(player, node)) {
            finish(player, session, request, PanelText.questKey("no_permission"), false, true);
            return;
        }
        QuestService service = questServices.get();
        if (service == null) {
            finish(player, session, request, PanelText.questKey(QuestResult.Status.STORAGE_ERROR), false, true);
            return;
        }
        if (!service.ready()) {
            finish(player, session, request, PanelText.questKey(service.unavailable()
                    ? QuestResult.Status.STORAGE_ERROR : QuestResult.Status.NOT_READY), false, true);
            return;
        }
        if (action == PanelAction.QUEST_PUBLISH) {
            publish(player, session, request, service);
            return;
        }

        String title = request.target().trim();
        QuestDefinition match = null;
        int matches = 0;
        for (QuestDefinition definition : service.contracts()) {
            if (!definition.title().equalsIgnoreCase(title)) continue;
            matches++;
            match = definition;
        }
        if (matches != 1) {
            // The command refuses an ambiguous title rather than guessing; the page must do the same.
            finish(player, session, request, PanelText.questKey(matches == 0 ? "unknown_quest" : "ambiguous"),
                    false, true);
            return;
        }
        UUID actor = player.getUUID();
        String exact = match.title();
        QuestRequest intent = switch (action) {
            case QUEST_TAKE -> new QuestRequest.Take(actor, exact);
            case QUEST_RELEASE -> new QuestRequest.Release(actor, exact);
            case QUEST_CANCEL -> new QuestRequest.Cancel(actor, exact);
            default -> throw new IllegalStateException("Not a contract move: " + action);
        };
        applyQuest(player, session, request, service, intent, exact);
    }

    private void publish(ServerPlayer player, Session session, PanelActionRequest request, QuestService service) {
        String[] parts = request.target().split("\\|", 5);
        if (parts.length != 5) {
            finish(player, session, request, PanelActionResultPayload.INVALID_REQUEST, false, true);
            return;
        }
        QuestObjectiveKind kind;
        try {
            kind = QuestObjectiveKind.valueOf(parts[0].trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException unknown) {
            finish(player, session, request, PanelText.questKey("target_invalid"), false, true);
            return;
        }
        if (kind == QuestObjectiveKind.ADMIN) {
            finish(player, session, request, PanelText.questKey(QuestResult.Status.REWARD_INVALID), false, true);
            return;
        }
        long target;
        long escrow;
        try {
            target = Long.parseLong(parts[1].trim());
            escrow = Long.parseLong(parts[2].trim());
        } catch (NumberFormatException notANumber) {
            finish(player, session, request, PanelText.questKey(QuestResult.Status.TARGET_INVALID), false, true);
            return;
        }
        String subject = parts[3].trim();
        if (subject.equalsIgnoreCase("any")) subject = "";
        if (!subject.isEmpty() && (subject.length() > PanelPayload.MAX_HINT
                || net.minecraft.resources.ResourceLocation.tryParse(subject) == null)) {
            finish(player, session, request, PanelText.questKey("subject_invalid"), false, true);
            return;
        }
        String title = parts[4].trim();
        QuestRequest.Publish intent;
        try {
            intent = new QuestRequest.Publish(player.getUUID(), title, kind, subject, target, escrow);
        } catch (IllegalArgumentException invalid) {
            finish(player, session, request, PanelText.questKey(QuestResult.Status.REWARD_INVALID), false, true);
            return;
        }
        applyQuest(player, session, request, service, intent, title);
    }

    private void applyQuest(ServerPlayer player, Session session, PanelActionRequest request, QuestService service,
            QuestRequest intent, String title) {
        service.apply(intent).whenComplete((result, failure) -> onServer(player, () -> {
            if (failure != null || result == null) {
                finish(player, session, request, PanelText.questKey(QuestResult.Status.STORAGE_ERROR), false, true);
                return;
            }
            finish(player, session, request, PanelText.questKey(result.status()), result.changed(), true,
                    questArguments(result, title));
        }));
    }

    /** The figures a contract sentence needs: the quest title, and the escrow on a publish or cancel. */
    private static String[] questArguments(QuestResult result, String title) {
        String named = result.detail() != null && !result.detail().isBlank() ? result.detail() : title;
        return switch (result.status()) {
            case PUBLISHED -> new String[]{named, String.valueOf(result.amount())};
            case CANCELLED -> new String[]{named, String.valueOf(result.quest() != null
                    ? result.quest().escrow() : result.amount())};
            case TAKEN, RELEASED, CONTRACT_TAKEN, CONTRACT_DONE, UNKNOWN_QUEST -> new String[]{named};
            case NOT_ENOUGH_SCRIP -> new String[]{String.valueOf(result.amount())};
            default -> new String[0];
        };
    }

    private void runTax(ServerPlayer player, Session session, PanelActionRequest request, PanelAction action) {
        TaxService service = TaxStorageLifecycle.service().orElse(null);
        if (service == null) {
            finish(player, session, request, PanelText.taxKey(TaxResult.Status.STORAGE_ERROR), false, true);
            return;
        }
        if (!PermissionNodes.check(player, PermissionNodes.TAX_PAY)) {
            finish(player, session, request, PanelText.taxKey(TaxResult.Status.NOT_PAYER), false, true);
            return;
        }
        UUID actor = player.getUUID();
        if (action == PanelAction.TAX_AUTODEBIT_ON || action == PanelAction.TAX_AUTODEBIT_OFF) {
            applyTax(player, session, request, service,
                    new TaxRequest.SetAutodebit(actor, TaxKind.ASSET, action == PanelAction.TAX_AUTODEBIT_ON));
            return;
        }
        // Paying everything open: one payment per invoice, in due order, so a partial balance settles the oldest first.
        Instant now = service.now();
        List<TaxInvoice> open = new ArrayList<>();
        for (TaxInvoice invoice : service.invoicesOf(actor)) {
            if (!invoice.settled()) open.add(invoice);
        }
        open.sort(Comparator.comparing(TaxInvoice::dueAt));
        if (open.isEmpty()) {
            finish(player, session, request, PanelText.taxKey(TaxResult.Status.SETTLED), false, true);
            return;
        }
        payNext(player, session, request, service, open, 0, 0L);
    }

    private void payNext(ServerPlayer player, Session session, PanelActionRequest request, TaxService service,
            List<TaxInvoice> invoices, int index, long paidSoFar) {
        if (index >= invoices.size()) {
            finish(player, session, request, PanelText.taxKey(TaxResult.Status.PAID), true, true,
                    String.valueOf(service.arrearsOf(player.getUUID(), service.now())));
            return;
        }
        TaxInvoice invoice = invoices.get(index);
        long amount = invoice.outstanding();
        if (amount < 1) {
            payNext(player, session, request, service, invoices, index + 1, paidSoFar);
            return;
        }
        applyTax(player, session, request, service, new TaxRequest.Pay(player.getUUID(), invoice.id(), amount,
                UUID.randomUUID()), () -> payNext(player, session, request, service, invoices, index + 1,
                paidSoFar + amount));
    }

    private void applyTax(ServerPlayer player, Session session, PanelActionRequest request, TaxService service,
            TaxRequest taxRequest) {
        applyTax(player, session, request, service, taxRequest, null);
    }

    private void applyTax(ServerPlayer player, Session session, PanelActionRequest request, TaxService service,
            TaxRequest taxRequest, Runnable after) {
        service.apply(taxRequest).whenComplete((result, failure) -> {
            MinecraftServer server = player.getServer();
            if (server == null) return;
            server.execute(() -> {
                if (failure != null || result == null) {
                    finish(player, session, request, PanelText.taxKey(TaxResult.Status.STORAGE_ERROR), false, true);
                    return;
                }
                if (!result.changed()) {
                    finish(player, session, request, PanelText.taxKey(result.status()), false, true);
                    return;
                }
                if (after != null) {
                    after.run();
                    return;
                }
                finish(player, session, request, PanelText.taxKey(result.status()), true, true,
                        String.valueOf(service.arrearsOf(player.getUUID(), service.now())));
            });
        });
    }

    private void finish(ServerPlayer player, Session session, PanelActionRequest request, String key, boolean success,
            boolean definite, String... arguments) {
        if (sessions.get(player.getUUID()) != session || player.hasDisconnected()) return;
        session.pending = false;
        if (session.revision == request.revision()) {
            reply(player, session, request, key, success, definite, arguments);
        }
        send(player, player.getServer(), session);
    }

    private void reply(ServerPlayer player, Session session, PanelActionRequest request, String key, boolean success,
            boolean definite, String... arguments) {
        packets.accept(player, new PanelActionResultPayload(PanelProtocol.ACTION_VERSION, session.menuId,
                (byte) session.page.ordinal(), request.requestId(), success, definite, key, List.of(arguments)));
    }

    // ---------------------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------------------

    private PanelPayload denied(Session session, PanelPage page) {
        return new PanelPayload(PanelProtocol.PROTOCOL_VERSION, session.menuId, session.revision, (byte) page.ordinal(),
                PanelPayload.DENIED, PanelPayload.Guild.empty(), PanelPayload.Quest.empty(),
                PanelPayload.Tax.empty(), PanelPayload.Claims.empty());
    }

    private static byte readiness(boolean present, boolean ready, boolean unavailable) {
        if (!present || unavailable) return PanelPayload.UNAVAILABLE;
        return ready ? PanelPayload.READY : PanelPayload.LOADING;
    }

    private static String guildNode(PanelAction action) {
        return switch (action) {
            case GUILD_CREATE -> PermissionNodes.GUILD_CREATE;
            case GUILD_INVITE -> PermissionNodes.GUILD_INVITE;
            case GUILD_ACCEPT -> PermissionNodes.GUILD_ACCEPT;
            case GUILD_LEAVE -> PermissionNodes.GUILD_LEAVE;
            case GUILD_KICK -> PermissionNodes.GUILD_KICK;
            case GUILD_TRANSFER -> PermissionNodes.GUILD_TRANSFER;
            case GUILD_RENAME, GUILD_DESCRIBE -> PermissionNodes.GUILD_MANAGE;
            case GUILD_DISBAND -> PermissionNodes.GUILD_DISBAND;
            default -> null;
        };
    }

    private static long arrearsOf(UUID player, ClaimKey key) {
        TaxService tax = TaxStorageLifecycle.service().orElse(null);
        if (tax == null || !tax.ready()) return 0L;
        return tax.arrearsForClaim(key, tax.now()).orElse(0L);
    }

    private static int suspendedClaims(UUID player, TaxService tax, Instant now) {
        ClaimService claims = ClaimStorageLifecycle.claimService().orElse(null);
        if (claims == null || !claims.ready()) return 0;
        Optional<Claim> own = claims.ownClaimOf(player);
        return own.isPresent() && claims.suspended(own.get().key()) ? 1 : 0;
    }

    private static long balanceOf(UUID player) {
        var currency = com.dave.nusacore.server.storage.CurrencyStorageLifecycle.service().orElse(null);
        if (currency == null || !currency.ready()) return 0L;
        return currency.balance(player).orElse(0L);
    }

    private static boolean online(MinecraftServer server, UUID id) {
        return server != null && server.getPlayerList().getPlayer(id) != null;
    }

    /** An online name, then the in-memory profile cache, then the raw id. Never a blocking lookup. */
    private static String nameOf(MinecraftServer server, UUID id) {
        return com.dave.nusacore.server.PlayerNames.of(server, id);
    }

    private static String clip(String value, int max) {
        if (value == null) return "";
        return value.length() <= max ? value : value.substring(0, max - 1) + "\u2026";
    }
}

