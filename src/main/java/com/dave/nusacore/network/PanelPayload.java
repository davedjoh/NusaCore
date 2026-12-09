package com.dave.nusacore.network;

import com.dave.nusacore.core.panel.PanelPage;
import com.dave.nusacore.core.panel.PickerEntry;
import com.dave.nusacore.core.panel.PlayerDirectory;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One /menu page that is not the land under the player: claims, guild, quests, contracts, tax, or profile.
 *
 * <p>One channel for six pages, because they share a lifecycle: a player opens a page, the server sends it, and the
 * page refreshes while it is open. A channel per page would mean six subscriptions, six close paths, and six
 * protocol versions for the same idea.
 *
 * <p>The payload carries only the section its {@code page} names. That keeps a guild page from shipping quest rows and
 * a tax page from shipping a member list, and it keeps every payload inside one packet. The one exception is the player
 * list: every page carries the same short list of names a picker may offer, because an invite and a trust entry start
 * on two different pages and both need it.
 *
 * <p>Every list is bounded and every string clipped before it goes on the wire, so a guild with 200 members or a quest
 * with a long title still encodes. The client renders this and nothing else: it never decides who may see a member
 * list, what a rename costs, or whether a page applies.
 */
public record PanelPayload(
        int protocolVersion,
        long menuId,
        long revision,
        byte page,
        byte readiness,
        Guild guild,
        Quest quest,
        Tax tax,
        Claims claims,
        Profile profile,
        Contracts contracts,
        List<PickerEntry> people) implements CustomPacketPayload {

    /** Ready to render. */
    public static final byte READY = 0;
    /** Storage behind this page is still loading. */
    public static final byte LOADING = 1;
    /** Storage failed for this session; the page says so and offers nothing. */
    public static final byte UNAVAILABLE = 2;
    /** The viewer may not open this page at all. */
    public static final byte DENIED = 3;

    public static final int MAX_NAME = 32;
    public static final int MAX_DESCRIPTION = 128;
    public static final int MAX_REWARD = 64;
    /** Longest objective hint. Long enough for a full registry path, short enough for one clipped line. */
    public static final int MAX_HINT = 96;
    public static final int MAX_LABEL = 64;
    public static final int MAX_MEMBERS = 24;
    public static final int MAX_INVITES = 8;
    public static final int MAX_DIRECTORY = 24;
    public static final int MAX_QUESTS = 32;
    public static final int MAX_INVOICES = 16;
    public static final int MAX_CLAIMS = 8;
    public static final int MAX_CONTRACTS = 8;
    public static final int MAX_PAYEES = 4;
    /** How many players the picker may carry. Chosen with {@link PlayerDirectory}, which owns the order. */
    public static final int MAX_PEOPLE = PlayerDirectory.MAX_ENTRIES;

    public static final Type<PanelPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("nusacore", "panel_v1"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PanelPayload> CODEC = StreamCodec.of(
            PanelPayload::write, PanelPayload::read);

    public PanelPayload {
        Objects.requireNonNull(guild, "guild");
        Objects.requireNonNull(quest, "quest");
        Objects.requireNonNull(tax, "tax");
        Objects.requireNonNull(claims, "claims");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(contracts, "contracts");
        Objects.requireNonNull(people, "people");
        people = List.copyOf(people);
        if (people.size() > MAX_PEOPLE) throw new IllegalArgumentException("Too many people");
        if (menuId < 1 || revision < 1) throw new IllegalArgumentException("Bad panel identity");
        if (page < 0 || page >= PanelPage.values().length) throw new IllegalArgumentException("Bad panel page");
    }

    /** Keeps every page that carries a profile but no player list readable at its old call shape. */
    public PanelPayload(int protocolVersion, long menuId, long revision, byte page, byte readiness, Guild guild,
            Quest quest, Tax tax, Claims claims, Profile profile) {
        this(protocolVersion, menuId, revision, page, readiness, guild, quest, tax, claims, profile,
                Contracts.empty(), List.of());
    }

    /** A profile page before contracts joined the wire. */
    public PanelPayload(int protocolVersion, long menuId, long revision, byte page, byte readiness, Guild guild,
            Quest quest, Tax tax, Claims claims, Profile profile, List<PickerEntry> people) {
        this(protocolVersion, menuId, revision, page, readiness, guild, quest, tax, claims, profile,
                Contracts.empty(), people);
    }

    /** Keeps every page that does not carry a profile readable at its old call shape. */
    public PanelPayload(int protocolVersion, long menuId, long revision, byte page, byte readiness, Guild guild,
            Quest quest, Tax tax, Claims claims) {
        this(protocolVersion, menuId, revision, page, readiness, guild, quest, tax, claims, Profile.empty(),
                Contracts.empty(), List.of());
    }

    public PanelPage pageKind() { return PanelPage.of(page); }

    /** The same page with the picker's player list attached. */
    public PanelPayload withPeople(List<PickerEntry> entries) {
        return new PanelPayload(protocolVersion, menuId, revision, page, readiness, guild, quest, tax, claims,
                profile, contracts, entries);
    }

    public boolean isCurrentProtocol() { return protocolVersion == PanelProtocol.PROTOCOL_VERSION; }

    public boolean ready() { return readiness == READY; }

    @Override public Type<PanelPayload> type() { return TYPE; }

    // ---------------------------------------------------------------------------------------------------------
    // Codec
    // ---------------------------------------------------------------------------------------------------------

    private static void write(RegistryFriendlyByteBuf buf, PanelPayload value) {
        buf.writeVarInt(value.protocolVersion());
        buf.writeLong(value.menuId());
        buf.writeLong(value.revision());
        buf.writeByte(value.page());
        buf.writeByte(value.readiness());
        switch (PanelPage.of(value.page())) {
            case GUILD -> value.guild().write(buf);
            case QUEST -> value.quest().write(buf);
            case TAX -> value.tax().write(buf);
            case CLAIMS -> value.claims().write(buf);
            case PROFILE -> value.profile().write(buf);
            case CONTRACTS -> value.contracts().write(buf);
            default -> { }
        }
        buf.writeByte(value.people().size());
        for (PickerEntry person : value.people()) {
            buf.writeUtf(person.name(), PickerEntry.MAX_NAME);
            buf.writeUtf(person.nusaId(), PickerEntry.MAX_NUSAID);
            buf.writeUUID(person.playerId());
            buf.writeBoolean(person.online());
        }
    }

    private static PanelPayload read(RegistryFriendlyByteBuf buf) {
        int version = buf.readVarInt();
        long menu = buf.readLong();
        long revision = buf.readLong();
        byte page = buf.readByte();
        byte readiness = buf.readByte();
        Guild guild = Guild.empty();
        Quest quest = Quest.empty();
        Tax tax = Tax.empty();
        Claims claims = Claims.empty();
        Profile profile = Profile.empty();
        Contracts contracts = Contracts.empty();
        switch (PanelPage.of(page)) {
            case GUILD -> guild = Guild.read(buf);
            case QUEST -> quest = Quest.read(buf);
            case TAX -> tax = Tax.read(buf);
            case CLAIMS -> claims = Claims.read(buf);
            case PROFILE -> profile = Profile.read(buf);
            case CONTRACTS -> contracts = Contracts.read(buf);
            default -> { }
        }
        int people = buf.readUnsignedByte();
        List<PickerEntry> list = new ArrayList<>(people);
        for (int index = 0; index < people; index++) {
            list.add(new PickerEntry(buf.readUtf(PickerEntry.MAX_NAME), buf.readUtf(PickerEntry.MAX_NUSAID),
                    buf.readUUID(), buf.readBoolean()));
        }
        return new PanelPayload(version, menu, revision, page, readiness, guild, quest, tax, claims, profile,
                contracts, list);
    }

    // ---------------------------------------------------------------------------------------------------------
    // Sections
    // ---------------------------------------------------------------------------------------------------------

    /**
     * The viewer's guild, or a directory when they have none.
     *
     * @param memberCap 0 when the server has no cap configured
     * @param viewerRole 0 owner, 1 member
     * @param createEnabled whether the server configured everything creation needs; the button exists only then
     * @param createPrice 0 when creation is free
     */
    public record Guild(String name, String description, int memberCount, int memberCap, byte viewerRole,
            long createdAtEpochSecond, List<Member> members, List<String> invites, List<Summary> directory,
            long createPrice, boolean createEnabled, long renamePrice, long describePrice, long balance) {
        public static final byte ROLE_OWNER = 0;
        public static final byte ROLE_MEMBER = 1;

        public Guild {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(description, "description");
            members = List.copyOf(members);
            invites = List.copyOf(invites);
            directory = List.copyOf(directory);
            if (members.size() > MAX_MEMBERS || invites.size() > MAX_INVITES || directory.size() > MAX_DIRECTORY) {
                throw new IllegalArgumentException("Too many guild entries");
            }
            if (name.length() > MAX_NAME || description.length() > MAX_DESCRIPTION) {
                throw new IllegalArgumentException("Guild text too long");
            }
        }

        public static Guild empty() {
            return new Guild("", "", 0, 0, ROLE_MEMBER, 0L, List.of(), List.of(), List.of(), 0L, false, 0L, 0L, 0L);
        }

        public boolean joined() { return !name.isEmpty(); }

        public boolean owner() { return viewerRole == ROLE_OWNER; }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(name, MAX_NAME);
            buf.writeUtf(description, MAX_DESCRIPTION);
            buf.writeVarInt(memberCount);
            buf.writeVarInt(memberCap);
            buf.writeByte(viewerRole);
            buf.writeLong(createdAtEpochSecond);
            buf.writeLong(createPrice);
            buf.writeBoolean(createEnabled);
            buf.writeLong(renamePrice);
            buf.writeLong(describePrice);
            buf.writeLong(balance);
            buf.writeByte(members.size());
            for (Member member : members) {
                buf.writeUtf(member.name(), MAX_NAME);
                buf.writeBoolean(member.online());
                buf.writeUUID(member.playerId());
                buf.writeByte(member.role());
            }
            buf.writeByte(invites.size());
            for (String invite : invites) buf.writeUtf(invite, MAX_NAME);
            buf.writeByte(directory.size());
            for (Summary entry : directory) {
                buf.writeUtf(entry.name(), MAX_NAME);
                buf.writeVarInt(entry.memberCount());
            }
        }

        static Guild read(RegistryFriendlyByteBuf buf) {
            String name = buf.readUtf(MAX_NAME);
            String description = buf.readUtf(MAX_DESCRIPTION);
            int memberCount = buf.readVarInt();
            int memberCap = buf.readVarInt();
            byte role = buf.readByte();
            long created = buf.readLong();
            long createPrice = buf.readLong();
            boolean createEnabled = buf.readBoolean();
            long renamePrice = buf.readLong();
            long describePrice = buf.readLong();
            long balance = buf.readLong();
            int members = buf.readUnsignedByte();
            List<Member> list = new ArrayList<>(members);
            for (int index = 0; index < members; index++) {
                list.add(new Member(buf.readUtf(MAX_NAME), buf.readBoolean(), buf.readUUID(), buf.readByte()));
            }
            int invites = buf.readUnsignedByte();
            List<String> inviteList = new ArrayList<>(invites);
            for (int index = 0; index < invites; index++) inviteList.add(buf.readUtf(MAX_NAME));
            int directory = buf.readUnsignedByte();
            List<Summary> summaryList = new ArrayList<>(directory);
            for (int index = 0; index < directory; index++) {
                summaryList.add(new Summary(buf.readUtf(MAX_NAME), buf.readVarInt()));
            }
            return new Guild(name, description, memberCount, memberCap, role, created, list, inviteList, summaryList,
                    createPrice, createEnabled, renamePrice, describePrice, balance);
        }
    }

    /** One member row. */
    public record Member(String name, boolean online, UUID playerId, byte role) {
        public Member {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(playerId, "playerId");
            if (name.isEmpty() || name.length() > MAX_NAME) throw new IllegalArgumentException("Bad member name");
        }

        public boolean owner() { return role == Guild.ROLE_OWNER; }
    }

    /** One row of the server-wide guild directory. */
    public record Summary(String name, int memberCount) {
        public Summary {
            Objects.requireNonNull(name, "name");
            if (name.isEmpty() || name.length() > MAX_NAME) throw new IllegalArgumentException("Bad guild name");
            if (memberCount < 0) throw new IllegalArgumentException("Negative member count");
        }
    }

    /**
     * The viewer's quests and points.
     *
     * <p>Daily and normal quests are separate lists because the page shows them as two tabs, and a tab that has to
     * filter on the client would be a rule the client owns. The server decides which list a quest belongs to.
     *
     * @param progress capped at {@code target} by the server, so a row can never read 7/5
     */
    public record Quest(long points, List<Row> daily, List<Row> player) {
        public Quest {
            daily = List.copyOf(daily);
            player = List.copyOf(player);
            if (daily.size() + player.size() > MAX_QUESTS) throw new IllegalArgumentException("Too many quests");
        }

        public static Quest empty() { return new Quest(0L, List.of(), List.of()); }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeLong(points);
            buf.writeByte(daily.size());
            for (Row row : daily) row.write(buf);
            buf.writeByte(player.size());
            for (Row row : player) row.write(buf);
        }

        static Quest read(RegistryFriendlyByteBuf buf) {
            long points = buf.readLong();
            int dailyCount = buf.readUnsignedByte();
            List<Row> daily = new ArrayList<>(dailyCount);
            for (int index = 0; index < dailyCount; index++) daily.add(Row.read(buf));
            int playerCount = buf.readUnsignedByte();
            List<Row> player = new ArrayList<>(playerCount);
            for (int index = 0; index < playerCount; index++) player.add(Row.read(buf));
            return new Quest(points, daily, player);
        }
    }

    /** One quest row: what it is, how far along, what it pays. */
    public record Row(String title, byte scope, byte kind, long target, long progress, String reward, boolean completed,
            boolean guild, String hint) {
        public Row {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(reward, "reward");
            hint = hint == null ? "" : hint;
            if (title.isEmpty() || title.length() > MAX_NAME) throw new IllegalArgumentException("Bad quest title");
            if (reward.length() > MAX_REWARD) throw new IllegalArgumentException("Bad reward summary");
            if (hint.length() > MAX_HINT) throw new IllegalArgumentException("Bad quest hint");
            if (target < 1) throw new IllegalArgumentException("A quest needs a target");
            if (progress < 0 || progress > target) throw new IllegalArgumentException("Progress out of range");
        }

        /** A row from before the objective hint joined the wire. */
        public Row(String title, byte scope, byte kind, long target, long progress, String reward, boolean completed,
                boolean guild) {
            this(title, scope, kind, target, progress, reward, completed, guild, "");
        }

        /** Progress as a percentage, for the bar. */
        public int percent() { return (int) Math.min(100, progress * 100 / target); }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(title, MAX_NAME);
            buf.writeByte(scope);
            buf.writeByte(kind);
            buf.writeVarLong(target);
            buf.writeVarLong(progress);
            buf.writeUtf(reward, MAX_REWARD);
            buf.writeBoolean(completed);
            buf.writeBoolean(guild);
            buf.writeUtf(hint, MAX_HINT);
        }

        static Row read(RegistryFriendlyByteBuf buf) {
            return new Row(buf.readUtf(MAX_NAME), buf.readByte(), buf.readByte(), buf.readVarLong(),
                    buf.readVarLong(), buf.readUtf(MAX_REWARD), buf.readBoolean(), buf.readBoolean(),
                    buf.readUtf(MAX_HINT));
        }
    }

    /**
     * The viewer's invoices and the autodebit switch.
     *
     * @param arrears the total still owed, which is what a pay button charges
     * @param suspendedClaims claims locked because their tax went unpaid
     */
    public record Tax(long arrears, boolean autodebit, int suspendedClaims, List<Invoice> invoices) {
        public Tax {
            invoices = List.copyOf(invoices);
            if (invoices.size() > MAX_INVOICES) throw new IllegalArgumentException("Too many invoices");
            if (arrears < 0) throw new IllegalArgumentException("Arrears cannot be negative");
        }

        public static Tax empty() { return new Tax(0L, false, 0, List.of()); }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeLong(arrears);
            buf.writeBoolean(autodebit);
            buf.writeVarInt(suspendedClaims);
            buf.writeByte(invoices.size());
            for (Invoice invoice : invoices) {
                buf.writeByte(invoice.kind());
                buf.writeUtf(invoice.label(), MAX_LABEL);
                buf.writeLong(invoice.amount());
                buf.writeLong(invoice.dueEpochSecond());
                buf.writeBoolean(invoice.overdue());
            }
        }

        static Tax read(RegistryFriendlyByteBuf buf) {
            long arrears = buf.readLong();
            boolean autodebit = buf.readBoolean();
            int suspended = buf.readVarInt();
            int count = buf.readUnsignedByte();
            List<Invoice> invoices = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                invoices.add(new Invoice(buf.readByte(), buf.readUtf(MAX_LABEL), buf.readLong(), buf.readLong(),
                        buf.readBoolean()));
            }
            return new Tax(arrears, autodebit, suspended, invoices);
        }
    }

    /** One invoice row. */
    public record Invoice(byte kind, String label, long amount, long dueEpochSecond, boolean overdue) {
        public Invoice {
            Objects.requireNonNull(label, "label");
            if (label.isEmpty() || label.length() > MAX_LABEL) throw new IllegalArgumentException("Bad label");
            if (amount < 0) throw new IllegalArgumentException("An invoice cannot be negative");
        }
    }

    /** Every claim the viewer owns, and the allowance that bounds the list. */
    public record Claims(int freeBlocks, long usedBlocks, long pricePerBlock, boolean canAdd, long arrears,
            boolean autodebit, int suspended, List<Claim> rows) {
        public Claims {
            rows = List.copyOf(rows);
            if (rows.size() > MAX_CLAIMS) throw new IllegalArgumentException("Too many claims");
            if (freeBlocks < 0 || usedBlocks < 0 || pricePerBlock < 0 || arrears < 0 || suspended < 0) {
                throw new IllegalArgumentException("Negative claim numbers");
            }
        }

        public static Claims empty() {
            return new Claims(0, 0L, 0L, false, 0L, false, 0, List.of());
        }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeVarInt(freeBlocks);
            buf.writeVarLong(usedBlocks);
            buf.writeVarLong(pricePerBlock);
            buf.writeBoolean(canAdd);
            buf.writeLong(arrears);
            buf.writeBoolean(autodebit);
            buf.writeVarInt(suspended);
            buf.writeByte(rows.size());
            for (Claim row : rows) {
                buf.writeUtf(row.dimension(), MAX_NAME);
                buf.writeVarInt(row.minX());
                buf.writeVarInt(row.minZ());
                buf.writeVarInt(row.maxX());
                buf.writeVarInt(row.maxZ());
                buf.writeVarInt(row.trusted());
                buf.writeLong(row.arrears());
                buf.writeBoolean(row.suspended());
            }
        }

        static Claims read(RegistryFriendlyByteBuf buf) {
            int freeBlocks = buf.readVarInt();
            long used = buf.readVarLong();
            long price = buf.readVarLong();
            boolean canAdd = buf.readBoolean();
            long arrears = buf.readLong();
            boolean autodebit = buf.readBoolean();
            int suspended = buf.readVarInt();
            int count = buf.readUnsignedByte();
            List<Claim> rows = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                rows.add(new Claim(buf.readUtf(MAX_NAME), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                        buf.readVarInt(), buf.readVarInt(), buf.readLong(), buf.readBoolean()));
            }
            return new Claims(freeBlocks, used, price, canAdd, arrears, autodebit, suspended, rows);
        }
    }

    /** One claim the viewer owns. A claim is a full-height rectangle, so it is two corners and not a chunk. */
    public record Claim(String dimension, int minX, int minZ, int maxX, int maxZ, int trusted, long arrears,
            boolean suspended) {
        public Claim {
            Objects.requireNonNull(dimension, "dimension");
            if (dimension.isEmpty() || dimension.length() > MAX_NAME) throw new IllegalArgumentException("Bad dimension");
            if (maxX < minX || maxZ < minZ) throw new IllegalArgumentException("Bad claim bounds");
            if (trusted < 0) throw new IllegalArgumentException("Negative trusted count");
            if (arrears < 0) throw new IllegalArgumentException("Arrears cannot be negative");
        }

        /** Width in blocks. */
        public int width() { return maxX - minX + 1; }

        /** Depth in blocks. */
        public int depth() { return maxZ - minZ + 1; }

        /** Area in blocks, which is what the allowance is spent by. */
        public long area() { return (long) width() * depth(); }
    }

    /**
     * The viewer's own identity plus the players they can pay right now.
     *
     * <p>A payee is online by construction: the list is the server's player list, so it never offers a name that a
     * payment could not reach. The NusaID may be empty for a player whose join record has not landed yet; the page
     * shows that honestly instead of inventing an id.
     *
     * @param payEnabled whether the viewer holds the node /pay checks, which decides if a button is drawn at all
     */
    public record Profile(String name, String nusaId, String guild, long balance, long claimedBlocks, int freeBlocks,
            boolean payEnabled, List<Payee> players) {
        public Profile {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nusaId, "nusaId");
            Objects.requireNonNull(guild, "guild");
            players = List.copyOf(players);
            if (name.length() > MAX_NAME) throw new IllegalArgumentException("Bad profile name");
            if (nusaId.length() > MAX_NAME || guild.length() > MAX_NAME) {
                throw new IllegalArgumentException("Profile text too long");
            }
            if (balance < 0 || claimedBlocks < 0 || freeBlocks < 0) {
                throw new IllegalArgumentException("Negative profile figure");
            }
            if (players.size() > MAX_PAYEES) throw new IllegalArgumentException("Too many payees");
        }

        public static Profile empty() {
            return new Profile("", "", "", 0L, 0L, 0, false, List.of());
        }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(name, MAX_NAME);
            buf.writeUtf(nusaId, MAX_NAME);
            buf.writeUtf(guild, MAX_NAME);
            buf.writeLong(balance);
            buf.writeLong(claimedBlocks);
            buf.writeVarInt(freeBlocks);
            buf.writeBoolean(payEnabled);
            buf.writeByte(players.size());
            for (Payee payee : players) {
                buf.writeUtf(payee.name(), MAX_NAME);
                buf.writeUtf(payee.nusaId(), MAX_NAME);
                buf.writeUtf(payee.guild(), MAX_NAME);
                buf.writeUUID(payee.playerId());
            }
        }

        static Profile read(RegistryFriendlyByteBuf buf) {
            String name = buf.readUtf(MAX_NAME);
            String nusaId = buf.readUtf(MAX_NAME);
            String guild = buf.readUtf(MAX_NAME);
            long balance = buf.readLong();
            long claimedBlocks = buf.readLong();
            int freeBlocks = buf.readVarInt();
            boolean payEnabled = buf.readBoolean();
            int count = buf.readUnsignedByte();
            List<Payee> players = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                players.add(new Payee(buf.readUtf(MAX_NAME), buf.readUtf(MAX_NAME), buf.readUtf(MAX_NAME),
                        buf.readUUID()));
            }
            return new Profile(name, nusaId, guild, balance, claimedBlocks, freeBlocks, payEnabled, players);
        }
    }

    /** One player the viewer may pay, as the page lists them. The UUID is the address; the name is display text. */
    public record Payee(String name, String nusaId, String guild, UUID playerId) {
        public Payee {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nusaId, "nusaId");
            Objects.requireNonNull(guild, "guild");
            Objects.requireNonNull(playerId, "playerId");
            if (name.isEmpty() || name.length() > MAX_NAME) throw new IllegalArgumentException("Bad payee name");
            if (nusaId.length() > MAX_NAME || guild.length() > MAX_NAME) {
                throw new IllegalArgumentException("Payee text too long");
            }
        }
    }

    /**
     * The contract board: one list for everyone, one for what the viewer took, one for what they published.
     *
     * <p>The server splits the lists because the client must not decide which row a button applies to. A contract that
     * is both published and taken by the viewer is impossible: a publisher cannot take their own contract.
     *
     * @param walletReady whether the Scrip balance could be read; a publish button without it is disabled
     */
    public record Contracts(long balance, boolean walletReady, boolean canTake, boolean canPublish, boolean canCancel,
            List<Contract> open, List<Contract> taken, List<Contract> published) {
        public Contracts {
            open = List.copyOf(open);
            taken = List.copyOf(taken);
            published = List.copyOf(published);
            if (open.size() > MAX_CONTRACTS || taken.size() > MAX_CONTRACTS
                    || published.size() > MAX_CONTRACTS) {
                throw new IllegalArgumentException("Too many contracts");
            }
            if (balance < 0) throw new IllegalArgumentException("A balance cannot be negative");
        }

        public static Contracts empty() {
            return new Contracts(0L, false, false, false, false, List.of(), List.of(), List.of());
        }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeVarLong(balance);
            buf.writeBoolean(walletReady);
            buf.writeBoolean(canTake);
            buf.writeBoolean(canPublish);
            buf.writeBoolean(canCancel);
            writeList(buf, open);
            writeList(buf, taken);
            writeList(buf, published);
        }

        private static void writeList(RegistryFriendlyByteBuf buf, List<Contract> rows) {
            buf.writeByte(rows.size());
            for (Contract row : rows) row.write(buf);
        }

        static Contracts read(RegistryFriendlyByteBuf buf) {
            long balance = buf.readVarLong();
            boolean walletReady = buf.readBoolean();
            boolean canTake = buf.readBoolean();
            boolean canPublish = buf.readBoolean();
            boolean canCancel = buf.readBoolean();
            return new Contracts(balance, walletReady, canTake, canPublish, canCancel,
                    readList(buf), readList(buf), readList(buf));
        }

        private static List<Contract> readList(RegistryFriendlyByteBuf buf) {
            int count = buf.readUnsignedByte();
            List<Contract> rows = new ArrayList<>(count);
            for (int index = 0; index < count; index++) rows.add(Contract.read(buf));
            return rows;
        }
    }

    /**
     * One contract row.
     *
     * @param person for the board and takings the publisher; for a published row the taker, empty while still open
     * @param taken whether a taker already holds it, which is what the published row reads as its status
     * @param progress the viewer's own progress; zero on a row that is not theirs to work on
     */
    public record Contract(String title, String hint, long target, long progress, long escrow, String person,
            boolean taken) {
        public Contract {
            Objects.requireNonNull(title, "title");
            Objects.requireNonNull(hint, "hint");
            Objects.requireNonNull(person, "person");
            if (title.isEmpty() || title.length() > MAX_NAME) throw new IllegalArgumentException("Bad contract title");
            if (hint.length() > MAX_HINT) throw new IllegalArgumentException("Bad contract hint");
            if (person.length() > MAX_NAME) throw new IllegalArgumentException("Bad contract person");
            if (target < 1) throw new IllegalArgumentException("A contract needs a target");
            if (progress < 0 || progress > target) throw new IllegalArgumentException("Progress out of range");
            if (escrow < 1) throw new IllegalArgumentException("A contract needs an escrow");
        }

        /** Progress as a percentage, for the bar on a taken contract. */
        public int percent() { return (int) Math.min(100, progress * 100 / target); }

        void write(RegistryFriendlyByteBuf buf) {
            buf.writeUtf(title, MAX_NAME);
            buf.writeUtf(hint, MAX_HINT);
            buf.writeVarLong(target);
            buf.writeVarLong(progress);
            buf.writeVarLong(escrow);
            buf.writeUtf(person, MAX_NAME);
            buf.writeBoolean(taken);
        }

        static Contract read(RegistryFriendlyByteBuf buf) {
            return new Contract(buf.readUtf(MAX_NAME), buf.readUtf(MAX_HINT), buf.readVarLong(), buf.readVarLong(),
                    buf.readVarLong(), buf.readUtf(MAX_NAME), buf.readBoolean());
        }
    }
}
