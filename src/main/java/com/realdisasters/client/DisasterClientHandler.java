package com.realdisasters.client;

import com.realdisasters.RealDisastersMod;
import com.realdisasters.RealDisastersMod.DisasterType;
import com.realdisasters.entity.DisasterEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

public class DisasterClientHandler {

    @Mod.EventBusSubscriber(modid = RealDisastersMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static class ModBusEvents {
        @SubscribeEvent
        public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
            event.registerEntityRenderer(RealDisastersMod.DISASTER_ENTITY.get(), DisasterDummyRenderer::new);
        }
    }

    @Mod.EventBusSubscriber(modid = RealDisastersMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
    public static class ForgeBusEvents {

        @SubscribeEvent
        public static void onRenderLevelStage(RenderLevelStageEvent event) {
            if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
            DisasterMeshRenderer.renderAll(
                    event.getPoseStack(),
                    event.getCamera().getPosition(),
                    event.getPartialTick()
            );
        }

        @SubscribeEvent
        public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null || mc.isPaused()) return;

            Vec3 cam = event.getCamera().getPosition();
            float time = (mc.level.getGameTime() + (float) event.getPartialTick());
            float totalShake = 0.0F;
            float rollShake = 0.0F;

            for (Entity e : mc.level.entitiesForRendering()) {
                if (!(e instanceof DisasterEntity d)) continue;
                double dist = cam.distanceTo(d.position());
                DisasterType type = d.getDisasterType();

                if (type == DisasterType.TORNADO && dist < 85.0D) {
                    float f = (float) Math.pow(1.0D - dist / 85.0D, 1.6D);
                    totalShake += f * 1.45F;
                    rollShake += f * 1.1F;
                } else if (type == DisasterType.METEOR && dist < 160.0D) {
                    if (d.getPhase() == 0 && dist < 90.0D) {
                        float f = (float) (1.0D - dist / 90.0D);
                        totalShake += f * 1.15F;
                    } else if (d.getPhase() == 1) {
                        int since = d.getAge() - d.getImpactTick();
                        if (since >= 0 && since < 75) {
                            float decay = (1.0F - since / 75.0F);
                            float distAtten = (float) Math.max(0.0D, 1.0D - dist / 160.0D);
                            float blast = decay * decay * distAtten * 5.8F;
                            totalShake += blast;
                            rollShake += blast * 0.85F;
                        }
                    }
                } else if (type == DisasterType.TSUNAMI && dist < 72.0D) {
                    float f = (float) Math.pow(1.0D - dist / 72.0D, 1.4D);
                    totalShake += f * 1.75F;
                    rollShake += f * 1.3F;
                } else if (type == DisasterType.EARTHQUAKE && dist < 85.0D) {
                    float f = (float) (1.0D - dist / 85.0D);
                    float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 25.0F, 45.0F);
                    float sMult = d.getPhase() == 1 ? 3.4F : 0.85F;
                    totalShake += f * env * sMult;
                    rollShake += f * env * sMult * 0.9F;
                } else if (type == DisasterType.VOLCANO && dist < 95.0D) {
                    float f = (float) (1.0D - dist / 95.0D);
                    float pulse = 0.55F + 0.45F * Mth.sin(time * 0.25F);
                    totalShake += f * (1.1F * pulse + d.getFlash() * 2.2F);
                }
            }

            if (totalShake > 0.01F) {
                totalShake = Math.min(totalShake, 6.2F);
                rollShake = Math.min(rollShake, 5.2F);
                float yawOff = (Mth.sin(time * 2.7F) * 0.65F + Mth.cos(time * 5.3F) * 0.35F) * totalShake;
                float pitchOff = (Mth.cos(time * 3.1F) * 0.65F + Mth.sin(time * 6.1F) * 0.35F) * totalShake;
                float rollOff = Mth.sin(time * 2.1F + 1.3F) * rollShake;

                event.setYaw(event.getYaw() + yawOff);
                event.setPitch(event.getPitch() + pitchOff);
                event.setRoll(event.getRoll() + rollOff);
            }
        }

        @SubscribeEvent
        public static void onFogColor(ViewportEvent.ComputeFogColor event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;

            Vec3 cam = event.getCamera().getPosition();
            float r = event.getRed();
            float g = event.getGreen();
            float b = event.getBlue();

            for (Entity e : mc.level.entitiesForRendering()) {
                if (!(e instanceof DisasterEntity d)) continue;
                double dist = cam.distanceTo(d.position());
                DisasterType type = d.getDisasterType();

                if (type == DisasterType.TORNADO && dist < 130.0D) {
                    float w = (float) (1.0D - dist / 130.0D) * 0.78F;
                    float flash = d.getFlash() * 0.45F;
                    // Ceu escuro azul-esverdeado classico de supercelula EF5 + clarao de raio!
                    float tr = Mth.clamp(0.11F + flash * 0.75F, 0.0F, 1.0F);
                    float tg = Mth.clamp(0.16F + flash * 0.80F, 0.0F, 1.0F);
                    float tb = Mth.clamp(0.18F + flash * 0.90F, 0.0F, 1.0F);
                    r = Mth.lerp(w, r, tr);
                    g = Mth.lerp(w, g, tg);
                    b = Mth.lerp(w, b, tb);
                } else if (type == DisasterType.METEOR && dist < 210.0D) {
                    float w = (float) (1.0D - dist / 210.0D);
                    float flash = d.getFlash() * w;
                    if (flash > 0.02F) {
                        r = Mth.lerp(Math.min(0.92F, flash * 1.1F), r, 1.0F);
                        g = Mth.lerp(Math.min(0.88F, flash * 1.0F), g, 0.84F);
                        b = Mth.lerp(Math.min(0.80F, flash * 0.9F), b, 0.56F);
                    } else if (d.getPhase() == 1) {
                        float haze = w * 0.45F;
                        r = Mth.lerp(haze, r, 0.45F);
                        g = Mth.lerp(haze, g, 0.34F);
                        b = Mth.lerp(haze, b, 0.28F);
                    }
                } else if (type == DisasterType.TSUNAMI && dist < 78.0D) {
                    float w = (float) (1.0D - dist / 78.0D) * 0.62F;
                    r = Mth.lerp(w, r, 0.36F);
                    g = Mth.lerp(w, g, 0.54F);
                    b = Mth.lerp(w, b, 0.62F);
                } else if (type == DisasterType.EARTHQUAKE && dist < 80.0D) {
                    float w = (float) (1.0D - dist / 80.0D) * (d.getPhase() == 1 ? 0.58F : 0.22F);
                    r = Mth.lerp(w, r, 0.48F);
                    g = Mth.lerp(w, g, 0.42F);
                    b = Mth.lerp(w, b, 0.34F);
                } else if (type == DisasterType.VOLCANO && dist < 130.0D) {
                    float w = (float) (1.0D - dist / 130.0D) * 0.80F;
                    float glow = d.getFlash() * 0.35F;
                    r = Mth.lerp(w, r, Mth.clamp(0.20F + glow, 0.0F, 1.0F));
                    g = Mth.lerp(w, g, Mth.clamp(0.12F + glow * 0.5F, 0.0F, 1.0F));
                    b = Mth.lerp(w, b, 0.10F);
                }
            }

            event.setRed(r);
            event.setGreen(g);
            event.setBlue(b);
        }

        @SubscribeEvent
        public static void onRenderFog(ViewportEvent.RenderFog event) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;

            Vec3 cam = event.getCamera().getPosition();
            float density = 0.0F;

            for (Entity e : mc.level.entitiesForRendering()) {
                if (!(e instanceof DisasterEntity d)) continue;
                double dist = cam.distanceTo(d.position());
                DisasterType type = d.getDisasterType();

                if (type == DisasterType.TORNADO && dist < 95.0D) {
                    density = Math.max(density, (float) (1.0D - dist / 95.0D) * 0.58F);
                } else if (type == DisasterType.TSUNAMI && dist < 55.0D) {
                    density = Math.max(density, (float) (1.0D - dist / 55.0D) * 0.68F);
                } else if (type == DisasterType.VOLCANO && dist < 105.0D) {
                    density = Math.max(density, (float) (1.0D - dist / 105.0D) * 0.64F);
                } else if (type == DisasterType.EARTHQUAKE && d.getPhase() == 1 && dist < 68.0D) {
                    density = Math.max(density, (float) (1.0D - dist / 68.0D) * 0.45F);
                }
            }

            if (density > 0.04F) {
                float origFar = event.getFarPlaneDistance();
                float targetFar = Mth.lerp(density, origFar, Math.min(origFar, 42.0F));
                event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), targetFar * 0.12F));
                event.setFarPlaneDistance(targetFar);
                event.setCanceled(true);
            }
        }
    }

    private static class DisasterDummyRenderer extends EntityRenderer<DisasterEntity> {
        private static final ResourceLocation WHITE = new ResourceLocation("minecraft", "textures/misc/white.png");

        protected DisasterDummyRenderer(EntityRendererProvider.Context ctx) {
            super(ctx);
        }

        @Override
        public ResourceLocation getTextureLocation(DisasterEntity entity) {
            return WHITE;
        }

        @Override
        public boolean shouldRender(DisasterEntity entity, Frustum frustum, double x, double y, double z) {
            return false;
        }
    }
}
