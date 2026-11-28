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
                    event.getCamera(),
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

                if (type == DisasterType.TORNADO && dist < 80.0D) {
                    float f = (float) Math.pow(1.0D - dist / 80.0D, 1.6D);
                    totalShake += f * 1.35F;
                    rollShake += f * 1.00F;
                } else if (type == DisasterType.METEOR && dist < 170.0D) {
                    if (d.getPhase() == 0 && dist < 100.0D) {
                        float f = (float) (1.0D - dist / 100.0D);
                        totalShake += f * 1.15F;
                    } else if (d.getPhase() == 1) {
                        int since = d.getAge() - d.getImpactTick();
                        if (since >= 0 && since < 80) {
                            float decay = (1.0F - since / 80.0F);
                            float distAtten = (float) Math.max(0.0D, 1.0D - dist / 170.0D);
                            float blast = decay * decay * distAtten * 5.8F;
                            totalShake += blast;
                            rollShake += blast * 0.85F;
                        }
                    }
                } else if (type == DisasterType.TSUNAMI && dist < 80.0D) {
                    float f = (float) Math.pow(1.0D - dist / 80.0D, 1.4D);
                    totalShake += f * 1.75F;
                    rollShake += f * 1.25F;
                } else if (type == DisasterType.EARTHQUAKE && dist < 88.0D) {
                    float f = (float) (1.0D - dist / 88.0D);
                    float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 25.0F, 45.0F);
                    float sMult = d.getPhase() == 1 ? 3.5F : 0.85F;
                    totalShake += f * env * sMult;
                    rollShake += f * env * sMult * 0.90F;
                } else if (type == DisasterType.VOLCANO && dist < 100.0D) {
                    float f = (float) (1.0D - dist / 100.0D);
                    float pulse = 0.55F + 0.45F * Mth.sin(time * 0.22F);
                    totalShake += f * (1.05F * pulse + d.getFlash() * 2.2F);
                }
            }

            if (totalShake > 0.01F) {
                totalShake = Math.min(totalShake, 6.2F);
                rollShake = Math.min(rollShake, 5.2F);
                float yawOff = (Mth.sin(time * 2.6F) * 0.65F + Mth.cos(time * 5.1F) * 0.35F) * totalShake;
                float pitchOff = (Mth.cos(time * 3.0F) * 0.65F + Mth.sin(time * 5.9F) * 0.35F) * totalShake;
                float rollOff = Mth.sin(time * 2.0F + 1.3F) * rollShake;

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

                if (type == DisasterType.TORNADO && dist < 170.0D) {
                    // Ceu azul-acinzentado dramatico de filme (NUNCA preto, para destacar as nuvens!)
                    float w = (float) (1.0D - dist / 170.0D) * 0.56F;
                    float flash = d.getFlash() * 0.45F;
                    float tr = Mth.clamp(0.36F + flash * 0.58F, 0.0F, 1.0F);
                    float tg = Mth.clamp(0.44F + flash * 0.54F, 0.0F, 1.0F);
                    float tb = Mth.clamp(0.50F + flash * 0.50F, 0.0F, 1.0F);
                    r = Mth.lerp(w, r, tr);
                    g = Mth.lerp(w, g, tg);
                    b = Mth.lerp(w, b, tb);
                } else if (type == DisasterType.METEOR && dist < 220.0D) {
                    float w = (float) (1.0D - dist / 220.0D);
                    float flash = d.getFlash() * w;
                    if (flash > 0.02F) {
                        r = Mth.lerp(Math.min(0.90F, flash * 1.1F), r, 1.0F);
                        g = Mth.lerp(Math.min(0.86F, flash * 1.0F), g, 0.86F);
                        b = Mth.lerp(Math.min(0.78F, flash * 0.9F), b, 0.60F);
                    } else if (d.getPhase() == 1) {
                        float haze = w * 0.36F;
                        r = Mth.lerp(haze, r, 0.56F);
                        g = Mth.lerp(haze, g, 0.46F);
                        b = Mth.lerp(haze, b, 0.38F);
                    }
                } else if (type == DisasterType.TSUNAMI && dist < 95.0D) {
                    float w = (float) (1.0D - dist / 95.0D) * 0.42F;
                    r = Mth.lerp(w, r, 0.48F);
                    g = Mth.lerp(w, g, 0.62F);
                    b = Mth.lerp(w, b, 0.68F);
                } else if (type == DisasterType.EARTHQUAKE && dist < 85.0D) {
                    float w = (float) (1.0D - dist / 85.0D) * (d.getPhase() == 1 ? 0.46F : 0.18F);
                    r = Mth.lerp(w, r, 0.60F);
                    g = Mth.lerp(w, g, 0.53F);
                    b = Mth.lerp(w, b, 0.44F);
                } else if (type == DisasterType.VOLCANO && dist < 155.0D) {
                    float w = (float) (1.0D - dist / 155.0D) * 0.58F;
                    float glow = d.getFlash() * 0.35F;
                    r = Mth.lerp(w, r, Mth.clamp(0.32F + glow, 0.0F, 1.0F));
                    g = Mth.lerp(w, g, Mth.clamp(0.24F + glow * 0.5F, 0.0F, 1.0F));
                    b = Mth.lerp(w, b, 0.21F);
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

                if (type == DisasterType.TORNADO && dist < 85.0D) {
                    // Nevoa bem leve para nunca esconder a supercelula no ceu!
                    density = Math.max(density, (float) (1.0D - dist / 85.0D) * 0.24F);
                } else if (type == DisasterType.TSUNAMI && dist < 55.0D) {
                    density = Math.max(density, (float) (1.0D - dist / 55.0D) * 0.34F);
                } else if (type == DisasterType.VOLCANO && dist < 100.0D) {
                    density = Math.max(density, (float) (1.0D - dist / 100.0D) * 0.36F);
                } else if (type == DisasterType.EARTHQUAKE && d.getPhase() == 1 && dist < 68.0D) {
                    density = Math.max(density, (float) (1.0D - dist / 68.0D) * 0.32F);
                }
            }

            if (density > 0.05F) {
                float origFar = event.getFarPlaneDistance();
                float targetFar = Mth.lerp(density, origFar, Math.min(origFar, 92.0F));
                event.setNearPlaneDistance(Math.min(event.getNearPlaneDistance(), targetFar * 0.16F));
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
