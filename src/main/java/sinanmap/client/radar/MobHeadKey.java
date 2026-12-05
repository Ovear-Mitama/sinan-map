package sinanmap.client.radar;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.axolotl.Axolotl;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.animal.equine.Llama;
import net.minecraft.world.entity.animal.feline.Cat;
import net.minecraft.world.entity.animal.fish.TropicalFish;
import net.minecraft.world.entity.animal.frog.Frog;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.parrot.Parrot;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.Strider;
import net.minecraft.world.entity.monster.Vex;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerData;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.trim.ArmorTrim;

final class MobHeadKey {

	static final MobHeadKey LOOKUP = new MobHeadKey();

	private int variant;

	private int equipment;

	private int type;

	private int baby;

	private MobHeadKey() {
	}

	static MobHeadKey of(LivingEntity entity) {
		MobHeadKey key = LOOKUP;
		key.type = EntityType.getKey(entity.getType()).hashCode();
		key.baby = entity.isBaby() ? 1 : 0;
		key.variant = variantOf(entity);
		key.equipment = equipmentOf(entity);
		return key;
	}

	private static int variantOf(LivingEntity entity) {
		int hash = 17;
		if (entity instanceof Villager villager) {
			VillagerData data = villager.getVillagerData();
			hash = mix(hash, System.identityHashCode(data.type().value()));
			hash = mix(hash, System.identityHashCode(data.profession().value()));
			hash = mix(hash, data.level());
		} else if (entity instanceof Horse horse) {
			hash = mix(hash, System.identityHashCode(horse.getVariant()));
			hash = mix(hash, System.identityHashCode(horse.getMarkings()));
		} else if (entity instanceof Llama llama) {
			hash = mix(hash, System.identityHashCode(llama.getVariant()));
		} else if (entity instanceof Sheep sheep) {
			hash = mix(hash, System.identityHashCode(sheep.getColor()));
		} else if (entity instanceof Cat cat) {
			hash = mix(hash, System.identityHashCode(cat.getVariant().value()));
			hash = mix(hash, cat.isTame() ? 1 : 0);
			hash = mix(hash, System.identityHashCode(cat.getCollarColor()));
		} else if (entity instanceof Wolf wolf) {
			hash = mix(hash, wolf.isTame() ? 1 : 0);
			hash = mix(hash, System.identityHashCode(wolf.getCollarColor()));
		} else if (entity instanceof IronGolem golem) {
			hash = mix(hash, System.identityHashCode(golem.getCrackiness()));
		} else if (entity instanceof TropicalFish fish) {
			hash = mix(hash, System.identityHashCode(fish.getPattern()));
			hash = mix(hash, System.identityHashCode(fish.getBaseColor()));
			hash = mix(hash, System.identityHashCode(fish.getPatternColor()));
		} else if (entity instanceof Pig pig) {
			hash = mix(hash, System.identityHashCode(pig.getVariant().value()));
		} else if (entity instanceof Chicken chicken) {
			hash = mix(hash, System.identityHashCode(chicken.getVariant().value()));
		} else if (entity instanceof Frog frog) {
			hash = mix(hash, System.identityHashCode(frog.getVariant().value()));
		} else if (entity instanceof Parrot parrot) {
			hash = mix(hash, System.identityHashCode(parrot.getVariant()));
		} else if (entity instanceof Axolotl axolotl) {
			hash = mix(hash, System.identityHashCode(axolotl.getVariant()));
		} else if (entity instanceof EnderMan enderman) {
			hash = mix(hash, enderman.isCreepy() ? 1 : 0);
		} else if (entity instanceof Slime slime) {
			hash = mix(hash, slime.getSize());
		} else if (entity instanceof Vex vex) {
			hash = mix(hash, vex.isCharging() ? 1 : 0);
		}
		return hash;
	}

	private static int equipmentOf(LivingEntity entity) {
		if (entity instanceof Player) {
			return 0;
		}
		int hash = 0;
		hash = mix(hash, slotOf(entity, EquipmentSlot.HEAD));
		if (entity instanceof AbstractHorse) {
			hash = mix(hash, slotOf(entity, EquipmentSlot.BODY));
			hash = mix(hash, slotOf(entity, EquipmentSlot.SADDLE));
		} else if (entity instanceof Pig || entity instanceof Strider) {
			hash = mix(hash, slotOf(entity, EquipmentSlot.SADDLE));
		}
		return hash;
	}

	private static int slotOf(LivingEntity entity, EquipmentSlot slot) {
		ItemStack stack = entity.getItemBySlot(slot);
		if (stack.isEmpty()) {
			return 0;
		}
		int hash = System.identityHashCode(stack.getItem());
		ArmorTrim trim = stack.get(DataComponents.TRIM);
		if (trim != null) {
			hash = mix(hash, System.identityHashCode(trim.material().value()));
			hash = mix(hash, System.identityHashCode(trim.pattern().value()));
		}
		return hash;
	}

	private static int mix(int hash, int value) {
		return hash * 31 + value;
	}

	MobHeadKey copy() {
		MobHeadKey snapshot = new MobHeadKey();
		snapshot.type = this.type;
		snapshot.baby = this.baby;
		snapshot.variant = this.variant;
		snapshot.equipment = this.equipment;
		return snapshot;
	}

	@Override
	public int hashCode() {
		return ((this.type * 31 + this.baby) * 31 + this.variant) * 31 + this.equipment;
	}

	@Override
	public boolean equals(Object other) {
		if (other == this) {
			return true;
		}
		if (!(other instanceof MobHeadKey key)) {
			return false;
		}
		return key.type == this.type && key.baby == this.baby
				&& key.variant == this.variant && key.equipment == this.equipment;
	}
}
