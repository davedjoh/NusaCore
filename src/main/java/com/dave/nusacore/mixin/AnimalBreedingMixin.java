package com.dave.nusacore.mixin;

import com.dave.nusacore.core.horse.HorseCapRules;
import com.dave.nusacore.core.quest.QuestObjectiveKind;
import com.dave.nusacore.server.horse.HorseCap;
import com.dave.nusacore.server.horse.IcysHorses;
import com.dave.nusacore.server.quest.QuestSignalRuntime;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Refuses a breeding that would push somebody past the horse cap.
 *
 * <p>Breeding is the second way a horse becomes owned, and it bypasses taming entirely, so a cap that only guarded
 * taming could be walked around with two animals and a handful of golden carrots. The refusal is at the head of
 * {@code spawnChildFromBreeding}: the foal does not exist yet, so nothing is spawned, nothing is bonded, and no
 * experience is paid. The parents' love is reset so they do not stand there retrying every tick.
 *
 * <p>Every player whose count would grow is checked, not just the one holding the food:
 * <ul>
 *   <li>the love cause of either parent — the player who fed them, because the horse mod bonds a foal to the
 *       breeder;</li>
 *   <li>the owner of either parent, because a foal from owned stock is bonded to the owner.</li>
 * </ul>
 * The owner is read through the horse mod's own {@code bh_getOwner}, and only when that owner is online. An offline
 * owner is skipped rather than guessed at, so this cannot lock a breeding for a player who is not there to be told why.
 */
@Mixin(Animal.class)
abstract class AnimalBreedingMixin {
    /** The player who fed the animals, captured before vanilla clears the love cause on success. */
    @Unique
    private ServerPlayer nusacore$questBreeder;

    @Inject(method = "spawnChildFromBreeding", at = @At("HEAD"), cancellable = true)
    private void nusacore$refuseOverCap(ServerLevel level, Animal mate, CallbackInfo ci) {
        nusacore$questBreeder = ((Animal) (Object) this).getLoveCause();
        if (nusacore$questBreeder == null && mate != null) {
            nusacore$questBreeder = mate.getLoveCause();
        }
        if (!HorseCap.enforced()) {
            return;
        }
        Animal self = (Animal) (Object) this;
        Set<ServerPlayer> candidates = new LinkedHashSet<>();
        nusacore$addBreeder(self, candidates);
        nusacore$addBreeder(mate, candidates);
        nusacore$addHorseOwner(level, self, candidates);
        nusacore$addHorseOwner(level, mate, candidates);

        for (ServerPlayer candidate : candidates) {
            HorseCapRules.Decision decision;
            try {
                decision = HorseCap.decide(candidate);
            } catch (RuntimeException failure) {
                continue;
            }
            if (decision.allowed()) {
                continue;
            }
            self.resetLove();
            if (mate != null) {
                mate.resetLove();
            }
            candidate.sendSystemMessage(HorseCap.refusalMessage());
            nusacore$questBreeder = null;
            ci.cancel();
            return;
        }
    }

    /** Feeds a successful breeding to the quest engine, naming the parent type as the subject. */
    @Inject(method = "spawnChildFromBreeding", at = @At("RETURN"))
    private void nusacore$countBreeding(ServerLevel level, Animal mate, CallbackInfo ci) {
        ServerPlayer breeder = nusacore$questBreeder;
        nusacore$questBreeder = null;
        if (breeder == null || breeder.isRemoved() || breeder.level().isClientSide()) {
            return;
        }
        Animal self = (Animal) (Object) this;
        QuestSignalRuntime.signal(breeder, QuestObjectiveKind.ENTITY_BREED,
                BuiltInRegistries.ENTITY_TYPE.getKey(self.getType()).toString());
    }

    /** The player who fed this animal, if any. */
    private static void nusacore$addBreeder(Animal animal, Set<ServerPlayer> candidates) {
        if (animal == null) {
            return;
        }
        ServerPlayer cause = animal.getLoveCause();
        if (cause != null) {
            candidates.add(cause);
        }
    }

    /** The online owner of this animal, if it has one. */
    private static void nusacore$addHorseOwner(ServerLevel level, Entity horse, Set<ServerPlayer> candidates) {
        Optional<UUID> owner = IcysHorses.ownerOf(horse);
        if (owner.isEmpty()) {
            return;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner.get());
        if (player != null) {
            candidates.add(player);
        }
    }
}
