package com.realdisasters.item;

import com.realdisasters.RealDisastersMod;
import com.realdisasters.RealDisastersMod.DisasterType;
import com.realdisasters.entity.DisasterEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class DisasterControllerItem extends Item {
    private static final String TAG_MODE = "DisasterMode";

    public DisasterControllerItem(Properties properties) {
        super(properties);
    }

    public static DisasterType getSelectedType(ItemStack stack) {
        CompoundTag tag = stack.getTag();
        if (tag == null || !tag.contains(TAG_MODE)) {
            return DisasterType.TORNADO;
        }
        return DisasterType.byId(tag.getInt(TAG_MODE));
    }

    public static void setSelectedType(ItemStack stack, DisasterType type) {
        stack.getOrCreateTag().putInt(TAG_MODE, type.ordinal());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);

        // Shift + Clique Direito = Troca o desastre
        if (player.isShiftKeyDown()) {
            DisasterType current = getSelectedType(stack);
            DisasterType[] all = DisasterType.values();
            DisasterType next = all[(current.ordinal() + 1) % all.length];
            setSelectedType(stack, next);

            if (!level.isClientSide) {
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7F, 1.15F + next.ordinal() * 0.08F);
                player.displayClientMessage(
                        Component.literal("Desastre selecionado: ").withStyle(ChatFormatting.GRAY)
                                .append(Component.literal(next.getDisplayName()).withStyle(next.getColor(), ChatFormatting.BOLD)),
                        true
                );
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }

        // Clique Direito normal = Invocar desastre ou limpar ativos
        DisasterType type = getSelectedType(stack);

        if (!level.isClientSide) {
            if (type == DisasterType.CLEAR) {
                List<DisasterEntity> active = level.getEntitiesOfClass(
                        DisasterEntity.class, player.getBoundingBox().inflate(450.0D)
                );
                int count = active.size();
                for (DisasterEntity d : active) {
                    d.discard();
                }
                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.9F, 1.0F);
                player.displayClientMessage(
                        Component.literal(count > 0
                                ? ("✔ " + count + " desastre(s) encerrado(s)!")
                                : "Nenhum desastre ativo por perto.")
                                .withStyle(ChatFormatting.GREEN),
                        true
                );
                player.getCooldowns().addCooldown(this, 10);
                return InteractionResultHolder.success(stack);
            }

            // Descobre onde o jogador esta mirando
            HitResult hit = player.pick(85.0D, 0.0F, false);
            Vec3 look = player.getLookAngle();
            Vec3 horiz = new Vec3(look.x, 0.0D, look.z);
            if (horiz.lengthSqr() < 0.0001D) {
                horiz = new Vec3(0.0D, 0.0D, 1.0D);
            } else {
                horiz = horiz.normalize();
            }

            double tx, ty, tz;
            if (hit.getType() == HitResult.Type.BLOCK && hit instanceof BlockHitResult bhr) {
                tx = bhr.getLocation().x;
                ty = bhr.getLocation().y;
                tz = bhr.getLocation().z;
            } else {
                tx = player.getX() + horiz.x * 38.0D;
                tz = player.getZ() + horiz.z * 38.0D;
                ty = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(tx), (int) Math.floor(tz));
            }

            DisasterEntity disaster = RealDisastersMod.DISASTER_ENTITY.get().create(level);
            if (disaster != null) {
                disaster.configure(type, tx, ty, tz, (float) horiz.x, (float) horiz.z);
                level.addFreshEntity(disaster);

                level.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.85F, 0.75F);
                player.displayClientMessage(
                        Component.literal("⚠ INVOCADO: ").withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                                .append(Component.literal(type.getDisplayName()).withStyle(type.getColor(), ChatFormatting.BOLD)),
                        true
                );
            }
            player.getCooldowns().addCooldown(this, 18);
        }

        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public Component getName(ItemStack stack) {
        DisasterType type = getSelectedType(stack);
        return Component.literal("Controlador de Desastres ")
                .withStyle(ChatFormatting.WHITE)
                .append(Component.literal("[" + type.getDisplayName() + "]").withStyle(type.getColor()));
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        DisasterType type = getSelectedType(stack);
        tooltip.add(Component.literal("Modo Atual: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(type.getDisplayName()).withStyle(type.getColor(), ChatFormatting.BOLD)));
        tooltip.add(Component.literal("• Clique Direito: ").withStyle(ChatFormatting.YELLOW)
                .append(Component.literal("Colocar desastre onde mirar").withStyle(ChatFormatting.WHITE)));
        tooltip.add(Component.literal("• Shift + Clique Direito: ").withStyle(ChatFormatting.AQUA)
                .append(Component.literal("Trocar o desastre").withStyle(ChatFormatting.WHITE)));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
