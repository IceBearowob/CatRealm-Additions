package ice.catrealmadditions.chat;

import cat.realm.gateway.api.CatrealmGateway;
import cat.realm.gateway.api.Friend;
import cat.realm.gateway.api.LandGroup;
import cat.realm.gateway.api.LandMember;
import cat.realm.gateway.api.Room;
import cat.realm.gateway.api.RoomMember;
import cat.realm.gateway.api.Shield;
import ice.catrealmadditions.CatRealmAdditionsClient;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Maintains an immutable, thread-safe index of known players from CatrealmGateway
 * (friends, shields, room members, land group members) for chat player-name matching.
 */
public final class GatewayPlayerIndex {
	private static boolean initialized;
	private static volatile Snapshot currentSnapshot = Snapshot.EMPTY;

	private GatewayPlayerIndex() {
	}

	public enum Relation {
		FRIEND(4),
		ROOM_MEMBER(3),
		SHIELDED(2),
		LAND_MEMBER(1),
		ONLINE(0);

		private final int rank;

		Relation(int rank) {
			this.rank = rank;
		}

		public boolean outranks(Relation other) {
			return this.rank > other.rank;
		}
	}

	public record PlayerEntry(
			String name,
			@Nullable UUID uuid,
			@Nullable String nick,
			Relation relation,
			boolean online,
			boolean doNotDisturb,
			boolean banned,
			String note
	) {
		public static PlayerEntry onlinePlayer(String name, @Nullable UUID uuid) {
			return new PlayerEntry(name, uuid, null, Relation.ONLINE, true, false, false, "");
		}
	}

	public record Snapshot(
			Map<String, PlayerEntry> byLowerName,
			Map<String, PlayerEntry> byLowerNick,
			List<String> sortedNicks,
			Map<UUID, PlayerEntry> byUuid
	) {
		public static final Snapshot EMPTY = new Snapshot(Map.of(), Map.of(), List.of(), Map.of());

		public Snapshot(
				Map<String, PlayerEntry> byLowerName,
				Map<String, PlayerEntry> byLowerNick,
				List<String> sortedNicks
		) {
			this(byLowerName, byLowerNick, sortedNicks, indexByUuid(byLowerName.values()));
		}

		public int playerCount() {
			return byLowerName.size();
		}

		public @Nullable PlayerEntry findByName(String name) {
			if (name.isEmpty()) {
				return null;
			}
			return byLowerName.get(name.toLowerCase(Locale.ROOT));
		}

		public @Nullable PlayerEntry findByNick(String nick) {
			if (nick.isEmpty()) {
				return null;
			}
			return byLowerNick.get(nick.toLowerCase(Locale.ROOT));
		}

		public @Nullable PlayerEntry findByUuid(@Nullable UUID uuid) {
			if (uuid == null) {
				return null;
			}
			return byUuid.get(uuid);
		}
	}

	public static void init() {
		if (initialized) {
			return;
		}
		initialized = true;

		CatrealmGateway gateway = CatrealmGateway.get();
		Runnable rebuild = GatewayPlayerIndex::rebuildFromGateway;

		gateway.onReady(rebuild);
		gateway.onClosed(() -> currentSnapshot = Snapshot.EMPTY);

		gateway.friends().onLoaded(rebuild);
		gateway.friends().onAdded(ignored -> rebuild.run());
		gateway.friends().onUpdated((before, after) -> rebuild.run());
		gateway.friends().onRemoved(ignored -> rebuild.run());

		gateway.shields().onLoaded(rebuild);
		gateway.shields().onAdded(ignored -> rebuild.run());
		gateway.shields().onUpdated((before, after) -> rebuild.run());
		gateway.shields().onRemoved(ignored -> rebuild.run());

		gateway.room().onChanged((before, after) -> rebuild.run());

		gateway.landGroups().onLoaded(rebuild);
		gateway.landGroups().onAdded(ignored -> rebuild.run());
		gateway.landGroups().onUpdated((before, after) -> rebuild.run());
		gateway.landGroups().onRemoved(ignored -> rebuild.run());

		if (gateway.isReady()) {
			rebuildFromGateway();
		}
	}

	public static Snapshot getSnapshot() {
		return currentSnapshot;
	}

	private static void rebuildFromGateway() {
		try {
			CatrealmGateway gateway = CatrealmGateway.get();
			currentSnapshot = buildSnapshot(
					gateway.friends().all(),
					gateway.shields().all(),
					gateway.room().get(),
					gateway.landGroups().all()
			);
		} catch (RuntimeException e) {
			CatRealmAdditionsClient.LOGGER.warn("[CRAdd] Failed to rebuild GatewayPlayerIndex", e);
		}
	}

	public static Snapshot buildSnapshot(
			Collection<Friend> friends,
			Collection<Shield> shields,
			Optional<Room> room,
			Collection<LandGroup> landGroups
	) {
		Map<String, PlayerEntry> byName = new HashMap<>();

		for (LandGroup group : landGroups) {
			for (LandMember member : group.members()) {
				putEntry(byName, new PlayerEntry(
						member.name(),
						member.uuid(),
						normalizeNick(member.nick(), member.name()),
						Relation.LAND_MEMBER,
						false,
						false,
						false,
						""
				));
			}
		}

		for (Shield shield : shields) {
			putEntry(byName, new PlayerEntry(
					shield.name(),
					shield.uuid(),
					normalizeNick(shield.nick(), shield.name()),
					Relation.SHIELDED,
					false,
					false,
					false,
					shield.note()
			));
		}

		room.ifPresent(r -> {
			for (RoomMember member : r.members()) {
				putEntry(byName, new PlayerEntry(
						member.name(),
						member.uuid(),
						normalizeNick(member.nick(), member.name()),
						Relation.ROOM_MEMBER,
						true,
						false,
						false,
						""
				));
			}
		});

		for (Friend friend : friends) {
			putEntry(byName, new PlayerEntry(
					friend.name(),
					friend.uuid(),
					normalizeNick(friend.nick(), friend.name()),
					Relation.FRIEND,
					friend.online(),
					friend.doNotDisturb(),
					friend.banned(),
					friend.note()
			));
		}

		return finalizeSnapshot(byName);
	}

	public static Snapshot mergeWithOnlinePlayers(Snapshot gatewaySnapshot, Collection<PlayerEntry> onlinePlayers) {
		if (onlinePlayers.isEmpty()) {
			return gatewaySnapshot;
		}
		Map<String, PlayerEntry> merged = new HashMap<>(gatewaySnapshot.byLowerName());
		for (PlayerEntry online : onlinePlayers) {
			if (online.name().isEmpty()) {
				continue;
			}
			String key = online.name().toLowerCase(Locale.ROOT);
			PlayerEntry existing = merged.get(key);
			if (existing == null) {
				merged.put(key, online);
			} else if (!existing.online() || (existing.uuid() == null && online.uuid() != null)) {
				merged.put(key, new PlayerEntry(
						existing.name(),
						existing.uuid() != null ? existing.uuid() : online.uuid(),
						existing.nick(),
						existing.relation(),
						true,
						existing.doNotDisturb(),
						existing.banned(),
						existing.note()
				));
			}
		}
		return finalizeSnapshot(merged);
	}

	public static Snapshot fromEntries(Collection<PlayerEntry> entries) {
		Map<String, PlayerEntry> byName = new HashMap<>();
		for (PlayerEntry entry : entries) {
			putEntry(byName, entry);
		}
		return finalizeSnapshot(byName);
	}

	private static void putEntry(Map<String, PlayerEntry> byName, PlayerEntry candidate) {
		if (candidate.name().isEmpty()) {
			return;
		}
		String key = candidate.name().toLowerCase(Locale.ROOT);
		PlayerEntry existing = byName.get(key);
		if (existing == null || candidate.relation().outranks(existing.relation())) {
			byName.put(key, candidate);
		}
	}

	private static Snapshot finalizeSnapshot(Map<String, PlayerEntry> byName) {
		if (byName.isEmpty()) {
			return Snapshot.EMPTY;
		}
		Map<String, PlayerEntry> byNick = new HashMap<>();
		for (PlayerEntry entry : byName.values()) {
			String nick = entry.nick();
			if (nick != null && nick.length() >= 2) {
				String nickKey = nick.toLowerCase(Locale.ROOT);
				if (!byName.containsKey(nickKey)) {
					byNick.putIfAbsent(nickKey, entry);
				}
			}
		}
		List<String> sortedNicks = byNick.values().stream()
				.map(PlayerEntry::nick)
				.filter(nick -> nick != null && !nick.isEmpty())
				.distinct()
				.sorted((a, b) -> Integer.compare(b.length(), a.length()))
				.toList();
		return new Snapshot(Map.copyOf(byName), Map.copyOf(byNick), sortedNicks, indexByUuid(byName.values()));
	}

	private static Map<UUID, PlayerEntry> indexByUuid(Collection<PlayerEntry> entries) {
		Map<UUID, PlayerEntry> byUuid = new HashMap<>();
		for (PlayerEntry entry : entries) {
			if (entry.uuid() != null) {
				byUuid.putIfAbsent(entry.uuid(), entry);
			}
		}
		return Map.copyOf(byUuid);
	}

	private static @Nullable String normalizeNick(@Nullable String nick, String name) {
		if (nick == null) {
			return null;
		}
		String trimmed = nick.trim();
		if (trimmed.isEmpty() || trimmed.equalsIgnoreCase(name)) {
			return null;
		}
		return trimmed;
	}
}
