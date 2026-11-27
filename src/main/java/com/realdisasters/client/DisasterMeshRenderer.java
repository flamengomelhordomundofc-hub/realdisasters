package com.realdisasters.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.realdisasters.RealDisastersMod.DisasterType;
import com.realdisasters.entity.DisasterEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

public class DisasterMeshRenderer {
    private static final float TWO_PI = (float) (Math.PI * 2.0D);

    // =========================================================================
    // MALHA 3D PROCEDURAL DO ASTEROIDE (1.280 TRIANGULOS + CRATERAS + NORMAIS)
    // Pre-calculada 1 unica vez na inicializacao -> 0 lag por frame!
    // =========================================================================
    private static final AsteroidGeometry ASTEROID_MESH = new AsteroidGeometry();

    public static void renderAll(PoseStack poseStack, Vec3 camPos, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        List<DisasterEntity> disasters = null;
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof DisasterEntity d) {
                if (disasters == null) disasters = new ArrayList<>(4);
                disasters.add(d);
            }
        }
        if (disasters == null || disasters.isEmpty()) return;

        // Direcao real do Sol no ceu do Minecraft para iluminacao 3D realista!
        float sunAngle = mc.level.getSunAngle(partialTick);
        float sunX = -Mth.sin(sunAngle);
        float sunY = Mth.cos(sunAngle);
        float sunZ = 0.28F;
        float sunLen = Mth.sqrt(sunX * sunX + sunY * sunY + sunZ * sunZ);
        sunX /= sunLen;
        sunY /= sunLen;
        sunZ /= sunLen;
        float dayLight = Mth.clamp(sunY * 1.35F + 0.48F, 0.25F, 1.0F);

        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.enableDepthTest();

        for (DisasterEntity d : disasters) {
            double ex = Mth.lerp(partialTick, d.xo, d.getX()) - camPos.x;
            double ey = Mth.lerp(partialTick, d.yo, d.getY()) - camPos.y;
            double ez = Mth.lerp(partialTick, d.zo, d.getZ()) - camPos.z;
            float time = d.getAge() + partialTick;

            poseStack.pushPose();
            poseStack.translate(ex, ey, ez);
            Matrix4f mat = poseStack.last().pose();

            switch (d.getDisasterType()) {
                case TORNADO -> renderRealisticTornado(mat, d, time, sunX, sunY, sunZ, dayLight);
                case METEOR -> renderRealisticMeteor(mat, d, time, sunX, sunY, sunZ, dayLight);
                case TSUNAMI -> renderRealisticTsunami(mat, d, time, sunX, sunY, sunZ, dayLight);
                case VOLCANO -> renderRealisticVolcano(mat, d, time, sunX, sunY, sunZ, dayLight);
                case EARTHQUAKE -> renderEarthquakeDust(mat, d, time, dayLight);
                default -> {}
            }

            poseStack.popPose();
        }

        // Restaura estado OpenGL limpo
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
    }

    // =========================================================================
    // 1. TORNADO EF5 — NUVEM SUPERCELULA VOLUMETRICA 3D + FUNIL 3 CASCAS
    // =========================================================================
    private static void renderRealisticTornado(Matrix4f mat, DisasterEntity d, float time,
                                               float sunX, float sunY, float sunZ, float dayLight) {
        float lifeEnv = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 85.0F, 90.0F);
        float cloudEnv = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 45.0F, 95.0F);
        float flash = d.getFlash();

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        // --- A) NUVEM SUPERCELULA REALISTA (4 camadas empilhadas + Wall Cloud + Mammatus) ---
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        renderSupercellCloudLayer(buf, mat, time, cloudEnv, flash, sunX, sunY, sunZ, dayLight,
                57.0F, 40.0F, 6.2F, 0.90F, 0.14F, 0.18F, 0.21F, 1.35F); // Wall Cloud baixa giratoria
        renderSupercellCloudLayer(buf, mat, time, cloudEnv, flash, sunX, sunY, sunZ, dayLight,
                64.5F, 74.0F, 8.8F, 0.84F, 0.19F, 0.24F, 0.27F, 0.92F); // Base escura com Mammatus
        renderSupercellCloudLayer(buf, mat, time, cloudEnv, flash, sunX, sunY, sunZ, dayLight,
                73.5F, 92.0F, 11.0F, 0.72F, 0.30F, 0.35F, 0.40F, 0.58F); // Corpo cumulus medio
        renderSupercellCloudLayer(buf, mat, time, cloudEnv, flash, sunX, sunY, sunZ, dayLight,
                84.0F, 104.0F, 10.5F, 0.54F, 0.48F, 0.53F, 0.59F, 0.35F); // Bigorna superior iluminada pelo Sol!
        BufferUploader.drawWithShader(buf.end());

        // --- B) FUNIL CURVO FLEXIVEL EM 3 CASCAS TRANSLUCIDAS ---
        // Crescimento real: o funil desce da nuvem ate o chao nos primeiros 4 segundos!
        float descentProgress = Mth.clamp(d.getAge() / 70.0F, 0.0F, 1.0F);
        float retractProgress = Mth.clamp((d.getMaxAge() - d.getAge()) / 85.0F, 0.0F, 1.0F);
        float reach = Math.min(descentProgress, retractProgress);
        if (reach > 0.04F) {
            float funnelBottom = (1.0F - reach) * 55.0F;
            float funnelTop = 62.0F;

            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            // Casca 0: Nucleo denso de condensacao escura
            renderFunnelShell(buf, mat, time, funnelBottom, funnelTop, 1.00F, 0.72F * lifeEnv,
                    0.22F, 0.25F, 0.28F, 0.34F, flash, sunX, sunZ, dayLight);
            // Casca 1: Camada intermediaria de vapor rodopiante
            renderFunnelShell(buf, mat, time, funnelBottom, funnelTop + 2.0F, 1.24F, 0.38F * lifeEnv,
                    0.35F, 0.39F, 0.43F, 0.25F, flash, sunX, sunZ, dayLight);
            // Casca 2: Bruma externa suave (elimina qualquer borda dura!)
            renderFunnelShell(buf, mat, time, Math.max(0.0F, funnelBottom - 1.0F), funnelTop + 4.0F, 1.56F, 0.16F * lifeEnv,
                    0.50F, 0.54F, 0.58F, 0.18F, flash, sunX, sunZ, dayLight);

            // --- C) COLAR DE POEIRA E DETRITOS NO SOLO (2 saias turbulentas) ---
            if (reach > 0.72F) {
                float dustAlpha = ((reach - 0.72F) / 0.28F) * lifeEnv;
                renderGroundDustCollar(buf, mat, time, dustAlpha, 1.0F, 0.36F, 0.31F, 0.26F, dayLight);
                renderGroundDustCollar(buf, mat, time, dustAlpha * 0.65F, 1.38F, 0.48F, 0.43F, 0.37F, dayLight);
            }

            // --- D) 4 FITAS HELICOIDAIS DE SUCCAO SUBINDO PELO VORTICE ---
            renderVortexRibbons(buf, mat, time, funnelBottom, funnelTop, lifeEnv, dayLight);

            BufferUploader.drawWithShader(buf.end());
        }
    }

    private static void renderSupercellCloudLayer(BufferBuilder buf, Matrix4f mat, float time,
                                                  float env, float flash,
                                                  float sunX, float sunY, float sunZ, float dayLight,
                                                  float baseY, float maxRadius, float puffAmp, float maxAlpha,
                                                  float baseR, float baseG, float baseB, float spinRate) {
        final int rings = 12;
        final int segs = 32;
        float radius = maxRadius * (0.45F + 0.55F * env);

        for (int r = 0; r < rings; r++) {
            float f0 = (float) r / rings;
            float f1 = (float) (r + 1) / rings;
            float rad0 = f0 * radius;
            float rad1 = f1 * radius;

            // Rotacao diferencial: centro do mesociclone gira mais rapido que a borda!
            float spin0 = time * 0.022F * spinRate * (1.75F - f0 * 1.15F);
            float spin1 = time * 0.022F * spinRate * (1.75F - f1 * 1.15F);

            for (int s = 0; s < segs; s++) {
                float a0 = (float) s / segs * TWO_PI;
                float a1 = (float) (s + 1) / segs * TWO_PI;

                emitCloudVertex(buf, mat, rad0, f0, a0, spin0, baseY, puffAmp, maxAlpha, env, flash, baseR, baseG, baseB, sunX, sunY, sunZ, dayLight, time);
                emitCloudVertex(buf, mat, rad1, f1, a0, spin1, baseY, puffAmp, maxAlpha, env, flash, baseR, baseG, baseB, sunX, sunY, sunZ, dayLight, time);
                emitCloudVertex(buf, mat, rad1, f1, a1, spin1, baseY, puffAmp, maxAlpha, env, flash, baseR, baseG, baseB, sunX, sunY, sunZ, dayLight, time);
                emitCloudVertex(buf, mat, rad0, f0, a1, spin0, baseY, puffAmp, maxAlpha, env, flash, baseR, baseG, baseB, sunX, sunY, sunZ, dayLight, time);
            }
        }
    }

    private static void emitCloudVertex(BufferBuilder buf, Matrix4f mat,
                                        float rad, float radialFrac, float angle, float spin,
                                        float baseY, float puffAmp, float maxAlpha, float env, float flash,
                                        float baseR, float baseG, float baseB,
                                        float sunX, float sunY, float sunZ, float dayLight, float time) {
        float ang = angle + spin;
        float ca = Mth.cos(ang);
        float sa = Mth.sin(ang);
        float x = ca * rad;
        float z = sa * rad;

        // Ruido organico multi-oitava (esculpe bolhas cumulus e mammatus reais!)
        float n1 = Mth.sin(x * 0.055F + time * 0.015F) * Mth.cos(z * 0.055F - time * 0.012F);
        float n2 = Mth.sin((x * 0.11F - z * 0.08F) + time * 0.026F) * 0.55F;
        float n3 = Mth.cos((x * 0.19F + z * 0.17F) - time * 0.032F) * 0.30F;
        float spiralBand = Mth.sin(angle * 3.0F - radialFrac * 7.5F + time * 0.04F) * 0.42F;
        float billow = (n1 + n2 + n3 + spiralBand) * 0.52F;

        // Curvatura natural da base de supercelula (rebaixada no centro, arqueada fora)
        float domeCurve = (radialFrac * radialFrac) * 6.5F - (1.0F - radialFrac) * 4.5F;
        float y = baseY + domeCurve + billow * puffAmp;

        // Borda externa suavizada ate transparencia 0 (sem poligonos secos!)
        float edgeFade = Mth.clamp((1.0F - radialFrac) * 2.2F, 0.0F, 1.0F);
        edgeFade = edgeFade * edgeFade * (3.0F - 2.0F * edgeFade);
        float alpha = Mth.clamp(maxAlpha * edgeFade * env * (0.82F + 0.18F * (billow + 0.5F)), 0.0F, 0.92F);

        // Auto-sombreamento 3D volumetico + luz do Sol + clarao interno de relampago!
        float sunSide = Mth.clamp((ca * sunX + sa * sunZ) * 0.35F + 0.55F + billow * 0.28F, 0.30F, 1.35F);
        float shade = (0.55F + 0.45F * radialFrac) * sunSide * dayLight;
        float lightningGlow = flash * Mth.clamp(1.25F - radialFrac * 1.4F, 0.0F, 1.0F);

        float cr = Mth.clamp(baseR * shade + lightningGlow * 0.72F, 0.0F, 1.0F);
        float cg = Mth.clamp(baseG * shade + lightningGlow * 0.80F, 0.0F, 1.0F);
        float cb = Mth.clamp(baseB * shade + lightningGlow * 0.96F, 0.0F, 1.0F);

        buf.vertex(mat, x, y, z).color(cr, cg, cb, alpha).endVertex();
    }

    private static void renderFunnelShell(BufferBuilder buf, Matrix4f mat, float time,
                                          float bottomY, float topY, float radiusMult, float baseAlpha,
                                          float rCol, float gCol, float bCol, float spinSpeed,
                                          float flash, float sunX, float sunZ, float dayLight) {
        final int rings = 24;
        final int segs = 22;

        for (int i = 0; i < rings; i++) {
            float h0 = (float) i / rings;
            float h1 = (float) (i + 1) / rings;
            float y0 = Mth.lerp(h0, bottomY, topY);
            float y1 = Mth.lerp(h1, bottomY, topY);

            float cx0 = funnelSpineX(h0, time);
            float cz0 = funnelSpineZ(h0, time);
            float cx1 = funnelSpineX(h1, time);
            float cz1 = funnelSpineZ(h1, time);

            float rad0 = funnelProfileRadius(h0) * radiusMult;
            float rad1 = funnelProfileRadius(h1) * radiusMult;

            float twist0 = time * spinSpeed + h0 * 6.8F;
            float twist1 = time * spinSpeed + h1 * 6.8F;

            // Suaviza topo (emendando na wall cloud) e ponta inferior
            float aEnv0 = Mth.clamp(h0 * 7.0F, 0.18F, 1.0F) * Mth.clamp((1.0F - h0) * 5.0F, 0.15F, 1.0F);
            float aEnv1 = Mth.clamp(h1 * 7.0F, 0.18F, 1.0F) * Mth.clamp((1.0F - h1) * 5.0F, 0.15F, 1.0F);

            for (int s = 0; s < segs; s++) {
                float a0 = (float) s / segs * TWO_PI;
                float a1 = (float) (s + 1) / segs * TWO_PI;

                emitFunnelVert(buf, mat, cx0, y0, cz0, rad0, a0, twist0, h0, baseAlpha * aEnv0, rCol, gCol, bCol, flash, sunX, sunZ, dayLight, time);
                emitFunnelVert(buf, mat, cx1, y1, cz1, rad1, a0, twist1, h1, baseAlpha * aEnv1, rCol, gCol, bCol, flash, sunX, sunZ, dayLight, time);
                emitFunnelVert(buf, mat, cx1, y1, cz1, rad1, a1, twist1, h1, baseAlpha * aEnv1, rCol, gCol, bCol, flash, sunX, sunZ, dayLight, time);
                emitFunnelVert(buf, mat, cx0, y0, cz0, rad0, a1, twist0, h0, baseAlpha * aEnv0, rCol, gCol, bCol, flash, sunX, sunZ, dayLight, time);
            }
        }
    }

    private static void emitFunnelVert(BufferBuilder buf, Matrix4f mat,
                                       float cx, float y, float cz, float rad,
                                       float angle, float twist, float h, float alpha,
                                       float rCol, float gCol, float bCol,
                                       float flash, float sunX, float sunZ, float dayLight, float time) {
        float ca = Mth.cos(angle);
        float sa = Mth.sin(angle);
        // Ondulacoes turbulentas em espiral subindo pelo funil
        float ripple = 1.0F + 0.085F * Mth.sin(angle * 3.0F + twist * 1.4F)
                + 0.045F * Mth.cos(h * 18.0F - time * 0.35F);
        float x = cx + ca * rad * ripple;
        float z = cz + sa * rad * ripple;

        // Listras diagonais de condensacao + iluminacao solar lateral + brilho de raio no topo
        float streak = 0.84F + 0.16F * Mth.sin(angle * 5.0F + twist * 1.8F);
        float sunRim = Mth.clamp((ca * sunX + sa * sunZ) * 0.38F + 0.72F, 0.35F, 1.25F);
        float heightDarken = 0.78F + 0.25F * (1.0F - h * 0.45F);
        float shade = streak * sunRim * heightDarken * dayLight;
        float lGlow = flash * h * 0.65F;

        float cr = Mth.clamp(rCol * shade + lGlow * 0.70F, 0.0F, 1.0F);
        float cg = Mth.clamp(gCol * shade + lGlow * 0.78F, 0.0F, 1.0F);
        float cb = Mth.clamp(bCol * shade + lGlow * 0.95F, 0.0F, 1.0F);
        float a = Mth.clamp(alpha * (0.85F + 0.15F * streak), 0.0F, 0.92F);

        buf.vertex(mat, x, y, z).color(cr, cg, cb, a).endVertex();
    }

    private static float funnelSpineX(float h, float time) {
        return Mth.sin(h * 3.1F - time * 0.085F) * 5.2F * Mth.sin(h * (float) Math.PI)
                + Mth.cos(h * 5.4F + time * 0.06F) * 1.5F * h;
    }

    private static float funnelSpineZ(float h, float time) {
        return Mth.cos(h * 2.8F - time * 0.072F) * 5.2F * Mth.sin(h * (float) Math.PI)
                + Mth.sin(h * 4.9F - time * 0.055F) * 1.5F * h;
    }

    private static float funnelProfileRadius(float h) {
        // Perfil realista de tornado EF5: base turbilhonada + tronco conico + bocal largo na Wall Cloud!
        float trunk = 3.9F + 11.2F * (float) Math.pow(h, 1.38D);
        float upperFlare = (float) Math.pow(Math.max(0.0F, h - 0.56F) / 0.44F, 2.3D) * 19.5F;
        return trunk + upperFlare;
    }

    private static void renderGroundDustCollar(BufferBuilder buf, Matrix4f mat, float time,
                                               float alphaScale, float radMult,
                                               float rCol, float gCol, float bCol, float dayLight) {
        final int rings = 6;
        final int segs = 22;
        for (int i = 0; i < rings; i++) {
            float f0 = (float) i / rings;
            float f1 = (float) (i + 1) / rings;
            float y0 = -0.8F + f0 * 14.5F;
            float y1 = -0.8F + f1 * 14.5F;
            float rad0 = (5.2F + f0 * 14.0F) * radMult;
            float rad1 = (5.2F + f1 * 14.0F) * radMult;
            float a0 = (1.0F - f0) * (1.0F - f0 * 0.35F) * 0.52F * alphaScale;
            float a1 = (1.0F - f1) * (1.0F - f1 * 0.35F) * 0.52F * alphaScale;

            for (int s = 0; s < segs; s++) {
                float ang0 = (float) s / segs * TWO_PI + time * 0.18F;
                float ang1 = (float) (s + 1) / segs * TWO_PI + time * 0.18F;
                float w0 = 1.0F + 0.14F * Mth.sin(ang0 * 4.0F - time * 0.25F);
                float w1 = 1.0F + 0.14F * Mth.sin(ang1 * 4.0F - time * 0.25F);

                float cr = rCol * dayLight;
                float cg = gCol * dayLight;
                float cb = bCol * dayLight;

                buf.vertex(mat, Mth.cos(ang0) * rad0 * w0, y0, Mth.sin(ang0) * rad0 * w0).color(cr, cg, cb, a0).endVertex();
                buf.vertex(mat, Mth.cos(ang0) * rad1 * w0, y1, Mth.sin(ang0) * rad1 * w0).color(cr, cg, cb, a1).endVertex();
                buf.vertex(mat, Mth.cos(ang1) * rad1 * w1, y1, Mth.sin(ang1) * rad1 * w1).color(cr, cg, cb, a1).endVertex();
                buf.vertex(mat, Mth.cos(ang1) * rad0 * w1, y0, Mth.sin(ang1) * rad0 * w1).color(cr, cg, cb, a0).endVertex();
            }
        }
    }

    private static void renderVortexRibbons(BufferBuilder buf, Matrix4f mat, float time,
                                            float bottomY, float topY, float lifeEnv, float dayLight) {
        final int ribbons = 4;
        final int steps = 28;
        float cr = 0.55F * dayLight;
        float cg = 0.58F * dayLight;
        float cb = 0.62F * dayLight;

        for (int rb = 0; rb < ribbons; rb++) {
            float phaseOffset = rb * (TWO_PI / ribbons);
            for (int i = 0; i < steps; i++) {
                float h0 = (float) i / steps;
                float h1 = (float) (i + 1) / steps;
                float y0 = Mth.lerp(h0, bottomY, topY);
                float y1 = Mth.lerp(h1, bottomY, topY);

                float ang0 = phaseOffset + h0 * 11.5F - time * 0.28F;
                float ang1 = phaseOffset + h1 * 11.5F - time * 0.28F;
                float r0 = funnelProfileRadius(h0) * 1.48F;
                float r1 = funnelProfileRadius(h1) * 1.48F;

                float x0 = funnelSpineX(h0, time) + Mth.cos(ang0) * r0;
                float z0 = funnelSpineZ(h0, time) + Mth.sin(ang0) * r0;
                float x1 = funnelSpineX(h1, time) + Mth.cos(ang1) * r1;
                float z1 = funnelSpineZ(h1, time) + Mth.sin(ang1) * r1;

                float halfW = 0.85F + h0 * 1.1F;
                float alpha0 = Mth.sin(h0 * (float) Math.PI) * 0.24F * lifeEnv;
                float alpha1 = Mth.sin(h1 * (float) Math.PI) * 0.24F * lifeEnv;

                buf.vertex(mat, x0, y0 - halfW, z0).color(cr, cg, cb, alpha0).endVertex();
                buf.vertex(mat, x0, y0 + halfW, z0).color(cr, cg, cb, alpha0).endVertex();
                buf.vertex(mat, x1, y1 + halfW, z1).color(cr, cg, cb, alpha1).endVertex();
                buf.vertex(mat, x1, y1 - halfW, z1).color(cr, cg, cb, alpha1).endVertex();
            }
        }
    }

    // =========================================================================
    // 2. METEORO — ASTEROIDE 3D DE 1.280 TRIANGULOS + PLASMA + ONDA DE CHOQUE
    // =========================================================================
    private static void renderRealisticMeteor(Matrix4f mat, DisasterEntity d, float time,
                                              float sunX, float sunY, float sunZ, float dayLight) {
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        if (d.getPhase() == 0) {
            // Vetor direcao de movimento do meteoro
            Vec3 vel = d.getDeltaMovement();
            if (vel.lengthSqr() < 0.001D) {
                vel = d.getTargetPos().subtract(d.position());
            }
            if (vel.lengthSqr() < 0.001D) {
                vel = new Vec3(0.0D, -1.0D, 0.0D);
            }
            vel = vel.normalize();
            float vx = (float) vel.x;
            float vy = (float) vel.y;
            float vz = (float) vel.z;

            // --- A) NUCLEO SOLIDO 3D DO ASTEROIDE (opaco, com crateras, fissuras incandescentes e sombra real!) ---
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();

            float scale = 5.6F;
            float rotY = time * 0.11F;
            float rotX = time * 0.075F;
            float cy = Mth.cos(rotY), sy = Mth.sin(rotY);
            float cx = Mth.cos(rotX), sx = Mth.sin(rotX);

            buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
            int triVerts = ASTEROID_MESH.vertexCount;
            for (int i = 0; i < triVerts; i++) {
                float ox = ASTEROID_MESH.px[i] * scale;
                float oy = ASTEROID_MESH.py[i] * scale;
                float oz = ASTEROID_MESH.pz[i] * scale;

                // Rotacao 3D realista (eixo X depois eixo Y)
                float ry1 = oy * cx - oz * sx;
                float rz1 = oy * sx + oz * cx;
                float rx = ox * cy + rz1 * sy;
                float ry = ry1;
                float rz = -ox * sy + rz1 * cy;

                float onx = ASTEROID_MESH.nx[i];
                float ony = ASTEROID_MESH.ny[i];
                float onz = ASTEROID_MESH.nz[i];
                float nry1 = ony * cx - onz * sx;
                float nrz1 = ony * sx + onz * cx;
                float nrx = onx * cy + nrz1 * sy;
                float nry = nry1;
                float nrz = -onx * sy + nrz1 * cy;

                // Aquecimento aerodinamico real na face frontal voltada para o vetor velocidade!
                float ramDot = nrx * vx + nry * vy + nrz * vz;
                float frontHeat = Mth.clamp((ramDot - 0.05F) * 1.15F, 0.0F, 1.0F);
                float fissure = ASTEROID_MESH.crevice[i];

                // Iluminacao solar + rocha basaltica real + brilho de plasma quente nas fissuras
                float sunDot = Mth.clamp(nrx * sunX + nry * sunY + nrz * sunZ, 0.0F, 1.0F);
                float rockLight = (0.20F + 0.72F * sunDot) * dayLight + 0.25F * frontHeat;

                float r = 0.28F * rockLight;
                float g = 0.24F * rockLight;
                float b = 0.22F * rockLight;

                // Fissuras de magma + ponta de estagnacao branco-dourada incandescente!
                float heat = Mth.clamp(frontHeat * 1.15F + fissure * (0.45F + 0.55F * frontHeat), 0.0F, 1.0F);
                if (heat > 0.12F) {
                    float h2 = heat * heat;
                    r = Mth.clamp(r + heat * 1.15F, 0.0F, 1.0F);
                    g = Mth.clamp(g + h2 * 0.92F, 0.0F, 1.0F);
                    b = Mth.clamp(b + h2 * heat * 0.72F, 0.0F, 1.0F);
                }

                buf.vertex(mat, rx, ry, rz).color(r, g, b, 1.0F).endVertex();
            }
            BufferUploader.drawWithShader(buf.end());

            // --- B) CONE DE PLASMA DE REENTRADA (BOW SHOCK) + CAUDA IONIZADA EM BRILHO ADITIVO ---
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            // Base ortonormal alinhada exatamente com a trajetoria do meteoro
            float ux = Math.abs(vy) > 0.92F ? 1.0F : 0.0F;
            float uy = Math.abs(vy) > 0.92F ? 0.0F : 1.0F;
            float uz = 0.0F;
            // right = normalize(vel x up)
            float rgtX = vy * uz - vz * uy;
            float rgtY = vz * ux - vx * uz;
            float rgtZ = vx * uy - vy * ux;
            float rLen = Mth.sqrt(rgtX * rgtX + rgtY * rgtY + rgtZ * rgtZ);
            rgtX /= rLen; rgtY /= rLen; rgtZ /= rLen;
            // trueUp = right x vel
            float upX = rgtY * vz - rgtZ * vy;
            float upY = rgtZ * vx - rgtX * vz;
            float upZ = rgtX * vy - rgtY * vx;

            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            renderPlasmaBowShock(buf, mat, time, vx, vy, vz, rgtX, rgtY, rgtZ, upX, upY, upZ, 1.0F, 0.85F, 42.0F);
            renderPlasmaBowShock(buf, mat, time, vx, vy, vz, rgtX, rgtY, rgtZ, upX, upY, upZ, 1.48F, 0.38F, 56.0F);
            BufferUploader.drawWithShader(buf.end());
            RenderSystem.defaultBlendFunc();
        } else {
            // --- C) POS-IMPACTO: BOLA DE FOGO + DOMO DE ONDA DE CHOQUE MACH EXPANDINDO EM 3D! ---
            int since = d.getAge() - d.getImpactTick();
            float t = Math.max(0.0F, since + (time - d.getAge()));
            if (t > 125.0F) return;

            RenderSystem.enableBlend();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            // 1. Bola de fogo incandescente + onda de choque aditiva
            if (t < 70.0F) {
                RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
                buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

                // Bola de fogo nuclear/bolide
                float fireProgress = t / 70.0F;
                float fireRadius = 6.5F + fireProgress * 22.0F;
                float fireAlpha = (1.0F - fireProgress) * (1.0F - fireProgress) * 0.88F;
                float fg = Mth.clamp(0.95F - fireProgress * 0.85F, 0.12F, 1.0F);
                float fb = Mth.clamp(0.75F - fireProgress * 1.45F, 0.02F, 0.75F);
                renderHemisphereDome(buf, mat, 0.0F, fireProgress * 8.0F, 0.0F, fireRadius, 1.0F, fg, fb, fireAlpha, 12, 22);

                // Domo da Onda de Choque supersonica expandindo ate 92 blocos!
                if (t < 48.0F) {
                    float shockP = t / 48.0F;
                    float shockR = 7.0F + shockP * 88.0F;
                    float shockAlpha = (1.0F - shockP) * 0.48F;
                    renderHemisphereDome(buf, mat, 0.0F, 0.0F, 0.0F, shockR, 1.0F, 0.90F, 0.74F, shockAlpha, 12, 26);
                }
                BufferUploader.drawWithShader(buf.end());
            }

            // 2. Anel de poeira e fumaca de impacto rasgando o chao
            RenderSystem.defaultBlendFunc();
            float dustP = Mth.clamp(t / 125.0F, 0.0F, 1.0F);
            float ringR = 10.0F + dustP * 58.0F;
            float ringAlpha = (1.0F - dustP) * 0.56F;
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
            renderDustBlastRing(buf, mat, ringR, 9.0F + dustP * 12.0F, 0.34F * dayLight, 0.30F * dayLight, 0.27F * dayLight, ringAlpha);
            BufferUploader.drawWithShader(buf.end());
        }
    }

    private static void renderPlasmaBowShock(BufferBuilder buf, Matrix4f mat, float time,
                                             float fx, float fy, float fz,
                                             float rx, float ry, float rz,
                                             float ux, float uy, float uz,
                                             float radiusMult, float maxAlpha, float tailLength) {
        final int rings = 18;
        final int segs = 20;

        for (int i = 0; i < rings; i++) {
            float t0 = (float) i / rings;
            float t1 = (float) (i + 1) / rings;

            // zLocal vai de +7.2 (nariz da onda de choque adiante da pedra) ate -tailLength (cauda)
            float z0 = 7.4F - t0 * (7.4F + tailLength);
            float z1 = 7.4F - t1 * (7.4F + tailLength);

            // Perfil parabolico real de onda de choque hipersonica
            float rad0 = Mth.sqrt(Math.max(0.001F, t0)) * 9.8F * radiusMult * (1.0F - t0 * 0.28F);
            float rad1 = Mth.sqrt(Math.max(0.001F, t1)) * 9.8F * radiusMult * (1.0F - t1 * 0.28F);

            float a0 = Mth.clamp((1.0F - t0) * (1.0F - t0 * 0.35F) * maxAlpha, 0.0F, 0.95F);
            float a1 = Mth.clamp((1.0F - t1) * (1.0F - t1 * 0.35F) * maxAlpha, 0.0F, 0.95F);

            // Gradiente termico de plasma: branco-amarelo no nariz -> laranja -> vermelho escuro na cauda
            float r0 = 1.0F;
            float g0 = Mth.clamp(1.05F - t0 * 1.15F, 0.14F, 1.0F);
            float b0 = Mth.clamp(0.95F - t0 * 2.4F, 0.02F, 0.95F);

            float r1 = 1.0F;
            float g1 = Mth.clamp(1.05F - t1 * 1.15F, 0.14F, 1.0F);
            float b1 = Mth.clamp(0.95F - t1 * 2.4F, 0.02F, 0.95F);

            for (int s = 0; s < segs; s++) {
                float ang0 = (float) s / segs * TWO_PI;
                float ang1 = (float) (s + 1) / segs * TWO_PI;

                float wob0 = 1.0F + 0.14F * t0 * Mth.sin(ang0 * 4.0F + t0 * 14.0F - time * 1.3F);
                float wob1 = 1.0F + 0.14F * t1 * Mth.sin(ang0 * 4.0F + t1 * 14.0F - time * 1.3F);
                float wob2 = 1.0F + 0.14F * t1 * Mth.sin(ang1 * 4.0F + t1 * 14.0F - time * 1.3F);
                float wob3 = 1.0F + 0.14F * t0 * Mth.sin(ang1 * 4.0F + t0 * 14.0F - time * 1.3F);

                emitOrientedRingVert(buf, mat, z0, rad0 * wob0, ang0, fx, fy, fz, rx, ry, rz, ux, uy, uz, r0, g0, b0, a0);
                emitOrientedRingVert(buf, mat, z1, rad1 * wob1, ang0, fx, fy, fz, rx, ry, rz, ux, uy, uz, r1, g1, b1, a1);
                emitOrientedRingVert(buf, mat, z1, rad1 * wob2, ang1, fx, fy, fz, rx, ry, rz, ux, uy, uz, r1, g1, b1, a1);
                emitOrientedRingVert(buf, mat, z0, rad0 * wob3, ang1, fx, fy, fz, rx, ry, rz, ux, uy, uz, r0, g0, b0, a0);
            }
        }
    }

    private static void emitOrientedRingVert(BufferBuilder buf, Matrix4f mat,
                                             float fwd, float rad, float angle,
                                             float fx, float fy, float fz,
                                             float rx, float ry, float rz,
                                             float ux, float uy, float uz,
                                             float r, float g, float b, float a) {
        float c = Mth.cos(angle) * rad;
        float s = Mth.sin(angle) * rad;
        float x = fx * fwd + rx * c + ux * s;
        float y = fy * fwd + ry * c + uy * s;
        float z = fz * fwd + rz * c + uz * s;
        buf.vertex(mat, x, y, z).color(r, g, b, a).endVertex();
    }

    // =========================================================================
    // 3. TSUNAMI — ONDA OCEANICA CURVA 3D REALISTA + ESPUMA NA CRISTA
    // =========================================================================
    private static void renderRealisticTsunami(Matrix4f mat, DisasterEntity d, float time,
                                               float sunX, float sunY, float sunZ, float dayLight) {
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 28.0F, 45.0F);
        if (env <= 0.02F) return;

        float fx = d.getDirX();
        float fz = d.getDirZ();
        float rx = -fz;
        float rz = fx;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        final int spanSlices = 26;
        final int profileSteps = 16;
        final float halfWidth = 39.0F;
        final float maxWaveHeight = 21.5F * env;

        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        // --- A) CORPO DA ONDA OCEANICA CURVA (perfil real de onda quebrando!) ---
        for (int s = 0; s < spanSlices; s++) {
            float u0 = -1.0F + 2.0F * s / spanSlices;
            float u1 = -1.0F + 2.0F * (s + 1) / spanSlices;

            for (int p = 0; p < profileSteps; p++) {
                float v0 = (float) p / profileSteps;
                float v1 = (float) (p + 1) / profileSteps;

                emitTsunamiWaterVert(buf, mat, u0, v0, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiWaterVert(buf, mat, u1, v0, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiWaterVert(buf, mat, u1, v1, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiWaterVert(buf, mat, u0, v1, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
            }
        }

        // --- B) CRISTA DE ESPUMA BRANCA TURBULENTA E ROLO FRONTAL ---
        for (int s = 0; s < spanSlices; s++) {
            float u0 = -1.0F + 2.0F * s / spanSlices;
            float u1 = -1.0F + 2.0F * (s + 1) / spanSlices;

            // Espuma na crista superior quebrando para frente
            for (int p = 0; p < 6; p++) {
                float f0 = (float) p / 6.0F;
                float f1 = (float) (p + 1) / 6.0F;
                emitTsunamiFoamVert(buf, mat, u0, f0, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, true);
                emitTsunamiFoamVert(buf, mat, u1, f0, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, true);
                emitTsunamiFoamVert(buf, mat, u1, f1, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, true);
                emitTsunamiFoamVert(buf, mat, u0, f1, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, true);
            }
            // Espuma fervilhante na base frontal batendo no chao
            for (int p = 0; p < 5; p++) {
                float f0 = (float) p / 5.0F;
                float f1 = (float) (p + 1) / 5.0F;
                emitTsunamiFoamVert(buf, mat, u0, f0, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, false);
                emitTsunamiFoamVert(buf, mat, u1, f0, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, false);
                emitTsunamiFoamVert(buf, mat, u1, f1, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, false);
                emitTsunamiFoamVert(buf, mat, u0, f1, halfWidth, maxWaveHeight, time, fx, fz, rx, rz, dayLight, env, false);
            }
        }

        BufferUploader.drawWithShader(buf.end());
    }

    private static void emitTsunamiWaterVert(BufferBuilder buf, Matrix4f mat,
                                             float spanU, float profV, float halfWidth, float maxH, float time,
                                             float fx, float fz, float rx, float rz,
                                             float sunX, float sunY, float sunZ, float dayLight, float env) {
        // Bordas laterais descem suavemente para parecer onda natural de oceano
        float edgeMask = Mth.clamp(1.0F - spanU * spanU * 0.92F, 0.0F, 1.0F);
        float edgeSmooth = Mth.sqrt(edgeMask);
        float organicWave = 1.0F
                + 0.10F * Mth.sin(spanU * 4.5F + time * 0.16F)
                + 0.06F * Mth.cos(spanU * 9.5F - time * 0.24F);
        float localH = maxH * edgeSmooth * organicWave;

        // Perfil parametrico de onda real:
        // profV = 0.0 (pe dianteiro) -> 0.36 (labio superior curvado para frente!) -> 1.0 (dorso traseiro)
        float forward;
        float height;
        if (profV < 0.36F) {
            float t = profV / 0.36F;
            float angle = t * (float) (Math.PI * 0.88D);
            // Face concava curvando para frente em tubo!
            forward = 4.2F - Mth.sin(angle) * 5.2F + (t * t) * 7.8F;
            height = (1.0F - Mth.cos(angle * 0.58F)) * localH * 1.04F;
        } else {
            float t = (profV - 0.36F) / 0.64F;
            forward = 6.8F - t * 32.0F;
            height = localH * (float) Math.pow(1.0F - t, 1.42D);
        }

        // Ondulacao dinamica na superficie da agua
        float ripple = Mth.sin(spanU * 14.0F + profV * 12.0F - time * 0.45F) * 0.42F * edgeSmooth;
        height = Math.max(-0.5F, height + ripple);
        float lateral = spanU * halfWidth;

        float x = rx * lateral + fx * forward;
        float z = rz * lateral + fz * forward;

        // Gradiente optico real da agua do mar:
        // Base = azul oceanico profundo -> Meio = verde-petroleo -> Crista fina = turquesa translucido brilhante!
        float crestGlow = Mth.clamp(1.0F - Math.abs(profV - 0.34F) * 3.8F, 0.0F, 1.0F);
        float sunGlint = Mth.clamp((fx * sunX + fz * sunZ) * 0.28F + sunY * 0.45F + 0.50F, 0.35F, 1.25F);
        float foamStreak = Mth.clamp(Mth.sin(spanU * 22.0F + profV * 16.0F - time * 0.55F) * 0.5F + 0.5F, 0.0F, 1.0F);
        float backFoam = (profV > 0.38F && profV < 0.72F) ? foamStreak * 0.26F : 0.0F;

        float r = Mth.clamp((0.03F + 0.18F * crestGlow + backFoam * 0.75F) * sunGlint * dayLight, 0.0F, 1.0F);
        float g = Mth.clamp((0.18F + 0.48F * crestGlow + backFoam * 0.85F) * sunGlint * dayLight, 0.0F, 1.0F);
        float b = Mth.clamp((0.28F + 0.48F * crestGlow + backFoam * 0.85F) * sunGlint * dayLight, 0.0F, 1.0F);

        float tailFade = profV > 0.78F ? (1.0F - profV) / 0.22F : 1.0F;
        float alpha = Mth.clamp((0.84F - 0.14F * crestGlow) * edgeSmooth * tailFade * env, 0.0F, 0.90F);

        buf.vertex(mat, x, height, z).color(r, g, b, alpha).endVertex();
    }

    private static void emitTsunamiFoamVert(BufferBuilder buf, Matrix4f mat,
                                            float spanU, float frac, float halfWidth, float maxH, float time,
                                            float fx, float fz, float rx, float rz, float dayLight, float env,
                                            boolean isCrestLip) {
        float edgeMask = Mth.clamp(1.0F - spanU * spanU * 0.90F, 0.0F, 1.0F);
        float edgeSmooth = Mth.sqrt(edgeMask);
        float organic = 1.0F
                + 0.10F * Mth.sin(spanU * 4.5F + time * 0.16F)
                + 0.06F * Mth.cos(spanU * 9.5F - time * 0.24F);
        float localH = maxH * edgeSmooth * organic;
        float boil = Mth.sin(spanU * 19.0F - time * 0.65F + frac * 6.0F) * 0.95F;

        float forward;
        float height;
        if (isCrestLip) {
            float ang = frac * (float) Math.PI * 1.15F;
            forward = 6.0F + Mth.sin(ang) * 3.8F + boil * 0.4F;
            height = localH * 0.97F + Mth.cos(ang) * 2.4F + boil * 0.55F;
        } else {
            float ang = frac * (float) Math.PI;
            forward = 4.6F + Mth.sin(ang) * 4.8F + boil * 0.5F;
            height = 0.2F + (1.0F - Mth.cos(ang)) * 2.5F + Math.abs(boil) * 0.55F;
        }

        float lateral = spanU * halfWidth;
        float x = rx * lateral + fx * forward;
        float z = rz * lateral + fz * forward;

        float fadeEnds = Mth.sin(frac * (float) Math.PI);
        float light = 0.78F + 0.22F * dayLight;
        float cr = Mth.clamp(0.86F * light, 0.0F, 1.0F);
        float cg = Mth.clamp(0.95F * light, 0.0F, 1.0F);
        float cb = Mth.clamp(0.98F * light, 0.0F, 1.0F);
        float alpha = Mth.clamp(fadeEnds * 0.84F * edgeSmooth * env, 0.0F, 0.88F);

        buf.vertex(mat, x, Math.max(0.0F, height), z).color(cr, cg, cb, alpha).endVertex();
    }

    // =========================================================================
    // 4. ERUPCAO VULCANICA — COLUNA PLINIANA 3D + NUVEM GUARDA-CHUVA + SURTO PIROCLASTICO
    // =========================================================================
    private static void renderRealisticVolcano(Matrix4f mat, DisasterEntity d, float time,
                                               float sunX, float sunY, float sunZ, float dayLight) {
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 35.0F, 85.0F);
        if (env <= 0.02F) return;
        float flash = d.getFlash();

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        // A) Brilho incandescente de magma na boca do vulcao (aditivo)
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float pulse = 0.85F + 0.15F * Mth.sin(time * 0.35F);
        renderHemisphereDome(buf, mat, 0.0F, 2.0F, 0.0F, 8.5F * pulse, 1.0F, 0.38F, 0.06F, 0.72F * env, 8, 18);
        BufferUploader.drawWithShader(buf.end());

        // B) Coluna Pliniana de 115 blocos + Nuvem Guarda-Chuva + Fluxo Piroclastico
        RenderSystem.defaultBlendFunc();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);

        float plumeHeight = Math.min(115.0F, 18.0F + d.getAge() * 1.15F);
        renderPlinianColumnShell(buf, mat, time, plumeHeight, 1.00F, 0.78F * env, flash, sunX, sunZ, dayLight);
        renderPlinianColumnShell(buf, mat, time, plumeHeight + 4.0F, 1.32F, 0.38F * env, flash, sunX, sunZ, dayLight);

        // Nuvem Guarda-Chuva gigante espalhando-se na estratosfera!
        if (plumeHeight > 65.0F) {
            float capEnv = Mth.clamp((plumeHeight - 65.0F) / 45.0F, 0.0F, 1.0F) * env;
            renderSupercellCloudLayer(buf, mat, time, capEnv, flash, sunX, sunY, sunZ, dayLight,
                    plumeHeight - 6.0F, 68.0F, 8.5F, 0.80F, 0.18F, 0.16F, 0.16F, 0.25F);
            renderSupercellCloudLayer(buf, mat, time, capEnv, flash, sunX, sunY, sunZ, dayLight,
                    plumeHeight + 3.0F, 76.0F, 9.5F, 0.62F, 0.28F, 0.26F, 0.25F, 0.16F);
        }

        // Onda de Fluxo Piroclastico rasteiro (cinzas superaquecidas rolando pelo chao!)
        float surgeR = Math.min(48.0F, 8.0F + d.getAge() * 0.14F);
        renderDustBlastRing(buf, mat, surgeR, 8.5F, 0.26F * dayLight + 0.08F, 0.21F * dayLight + 0.03F, 0.19F * dayLight, 0.55F * env);

        BufferUploader.drawWithShader(buf.end());
    }

    private static void renderPlinianColumnShell(BufferBuilder buf, Matrix4f mat, float time,
                                                 float height, float radMult, float baseAlpha,
                                                 float flash, float sunX, float sunZ, float dayLight) {
        final int rings = 20;
        final int segs = 20;

        for (int i = 0; i < rings; i++) {
            float h0 = (float) i / rings;
            float h1 = (float) (i + 1) / rings;
            float y0 = 2.0F + h0 * height;
            float y1 = 2.0F + h1 * height;

            float rad0 = (4.5F + h0 * 15.5F + (float) Math.pow(h0, 3.0D) * 14.0F) * radMult;
            float rad1 = (4.5F + h1 * 15.5F + (float) Math.pow(h1, 3.0D) * 14.0F) * radMult;

            float a0 = baseAlpha * Mth.clamp((1.0F - h0) * 4.5F, 0.12F, 1.0F);
            float a1 = baseAlpha * Mth.clamp((1.0F - h1) * 4.5F, 0.12F, 1.0F);

            for (int s = 0; s < segs; s++) {
                float ang0 = (float) s / segs * TWO_PI;
                float ang1 = (float) (s + 1) / segs * TWO_PI;

                emitAshVert(buf, mat, y0, rad0, ang0, h0, a0, flash, sunX, sunZ, dayLight, time);
                emitAshVert(buf, mat, y1, rad1, ang0, h1, a1, flash, sunX, sunZ, dayLight, time);
                emitAshVert(buf, mat, y1, rad1, ang1, h1, a1, flash, sunX, sunZ, dayLight, time);
                emitAshVert(buf, mat, y0, rad0, ang1, h0, a0, flash, sunX, sunZ, dayLight, time);
            }
        }
    }

    private static void emitAshVert(BufferBuilder buf, Matrix4f mat,
                                    float y, float rad, float angle, float h, float alpha,
                                    float flash, float sunX, float sunZ, float dayLight, float time) {
        float ca = Mth.cos(angle);
        float sa = Mth.sin(angle);
        // Lobulos convectivos de fumaca subindo continuamente
        float billow = 1.0F
                + 0.14F * Mth.sin(h * 14.0F - time * 0.28F + angle * 3.0F)
                + 0.08F * Mth.cos(h * 22.0F - time * 0.40F - angle * 5.0F);

        float x = ca * rad * billow;
        float z = sa * rad * billow;

        float sunSide = Mth.clamp((ca * sunX + sa * sunZ) * 0.35F + 0.72F, 0.35F, 1.20F);
        // Reflexo alaranjado do magma na parte baixa da coluna!
        float magmaUnderGlow = Mth.clamp((1.0F - h * 2.8F), 0.0F, 1.0F);
        float lGlow = flash * Mth.clamp(h * 1.4F, 0.0F, 1.0F);

        float r = Mth.clamp(0.18F * sunSide * dayLight + magmaUnderGlow * 0.82F + lGlow * 0.72F, 0.0F, 1.0F);
        float g = Mth.clamp(0.16F * sunSide * dayLight + magmaUnderGlow * 0.30F + lGlow * 0.70F, 0.0F, 1.0F);
        float b = Mth.clamp(0.16F * sunSide * dayLight + magmaUnderGlow * 0.05F + lGlow * 0.90F, 0.0F, 1.0F);

        buf.vertex(mat, x, y, z).color(r, g, b, alpha).endVertex();
    }

    // =========================================================================
    // 5. TERREMOTO — CORTINA DE POEIRA SISMICA 3D
    // =========================================================================
    private static void renderEarthquakeDust(Matrix4f mat, DisasterEntity d, float time, float dayLight) {
        if (d.getPhase() == 0) return;
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 65.0F, 60.0F);
        if (env <= 0.02F) return;

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        float r = 12.0F + Mth.clamp((d.getAge() - 55) * 0.25F, 0.0F, 34.0F);
        renderDustBlastRing(buf, mat, r, 7.5F, 0.46F * dayLight, 0.40F * dayLight, 0.32F * dayLight, 0.34F * env);
        BufferUploader.drawWithShader(buf.end());
    }

    // =========================================================================
    // PRIMITIVAS VOLUMETRICAS AUXILIARES
    // =========================================================================
    private static void renderHemisphereDome(BufferBuilder buf, Matrix4f mat,
                                             float cx, float cy, float cz, float radius,
                                             float r, float g, float b, float alpha,
                                             int latRings, int lonSegs) {
        for (int i = 0; i < latRings; i++) {
            float phi0 = (float) i / latRings * (float) (Math.PI * 0.52D);
            float phi1 = (float) (i + 1) / latRings * (float) (Math.PI * 0.52D);
            float y0 = cy + Mth.sin(phi0) * radius;
            float y1 = cy + Mth.sin(phi1) * radius;
            float r0 = Mth.cos(phi0) * radius;
            float r1 = Mth.cos(phi1) * radius;

            for (int j = 0; j < lonSegs; j++) {
                float t0 = (float) j / lonSegs * TWO_PI;
                float t1 = (float) (j + 1) / lonSegs * TWO_PI;
                float c0 = Mth.cos(t0), s0 = Mth.sin(t0);
                float c1 = Mth.cos(t1), s1 = Mth.sin(t1);

                buf.vertex(mat, cx + c0 * r0, y0, cz + s0 * r0).color(r, g, b, alpha).endVertex();
                buf.vertex(mat, cx + c0 * r1, y1, cz + s0 * r1).color(r, g, b, alpha * 0.85F).endVertex();
                buf.vertex(mat, cx + c1 * r1, y1, cz + s1 * r1).color(r, g, b, alpha * 0.85F).endVertex();
                buf.vertex(mat, cx + c1 * r0, y0, cz + s1 * r0).color(r, g, b, alpha).endVertex();
            }
        }
    }

    private static void renderDustBlastRing(BufferBuilder buf, Matrix4f mat,
                                            float radius, float height,
                                            float r, float g, float b, float alpha) {
        final int segs = 28;
        final float innerR = Math.max(2.0F, radius * 0.62F);
        for (int i = 0; i < segs; i++) {
            float a0 = (float) i / segs * TWO_PI;
            float a1 = (float) (i + 1) / segs * TWO_PI;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);

            // Parede frontal de poeira rolando
            buf.vertex(mat, c0 * radius, 0.0F, s0 * radius).color(r, g, b, alpha).endVertex();
            buf.vertex(mat, c0 * innerR, height, s0 * innerR).color(r, g, b, 0.0F).endVertex();
            buf.vertex(mat, c1 * innerR, height, s1 * innerR).color(r, g, b, 0.0F).endVertex();
            buf.vertex(mat, c1 * radius, 0.0F, s1 * radius).color(r, g, b, alpha).endVertex();
        }
    }

    // =========================================================================
    // GERADOR PROCEDURAL DE ASTEROIDE 3D COM CRATERAS REAIS (1.280 TRIANGULOS)
    // =========================================================================
    private static class AsteroidGeometry {
        final float[] px, py, pz;
        final float[] nx, ny, nz;
        final float[] crevice;
        final int vertexCount;

        // 7 crateras reais distribuidas na superficie do asteroide (dirX, dirY, dirZ, raioAngular, profundidade)
        private static final float[][] CRATERS = {
                { 0.68F,  0.55F,  0.48F, 0.56F, 0.20F},
                {-0.76F,  0.34F, -0.55F, 0.48F, 0.18F},
                { 0.18F, -0.82F,  0.54F, 0.52F, 0.19F},
                {-0.42F, -0.52F,  0.74F, 0.42F, 0.15F},
                { 0.78F, -0.26F, -0.57F, 0.44F, 0.16F},
                {-0.24F,  0.88F, -0.41F, 0.38F, 0.14F},
                { 0.12F,  0.14F, -0.98F, 0.46F, 0.17F}
        };

        AsteroidGeometry() {
            float t = (1.0F + Mth.sqrt(5.0F)) * 0.5F;
            float[][] baseVerts = {
                    norm(-1,  t,  0), norm( 1,  t,  0), norm(-1, -t,  0), norm( 1, -t,  0),
                    norm( 0, -1,  t), norm( 0,  1,  t), norm( 0, -1, -t), norm( 0,  1, -t),
                    norm( t,  0, -1), norm( t,  0,  1), norm(-t,  0, -1), norm(-t,  0,  1)
            };
            int[][] baseFaces = {
                    {0,11,5},{0,5,1},{0,1,7},{0,7,10},{0,10,11},
                    {1,5,9},{5,11,4},{11,10,2},{10,7,6},{7,1,8},
                    {3,9,4},{3,4,2},{3,2,6},{3,6,8},{3,8,9},
                    {4,9,5},{2,4,11},{6,2,10},{8,6,7},{9,8,1}
            };

            List<float[]> tris = new ArrayList<>(1280 * 3);
            for (int[] f : baseFaces) {
                subdivide(baseVerts[f[0]], baseVerts[f[1]], baseVerts[f[2]], 3, tris);
            }

            this.vertexCount = tris.size();
            this.px = new float[vertexCount];
            this.py = new float[vertexCount];
            this.pz = new float[vertexCount];
            this.nx = new float[vertexCount];
            this.ny = new float[vertexCount];
            this.nz = new float[vertexCount];
            this.crevice = new float[vertexCount];

            // Esculpe cada vertice com forma triaxial assimetrica, rochas e crateras!
            for (int i = 0; i < vertexCount; i++) {
                float[] dir = tris.get(i);
                float[] disp = sculptPoint(dir[0], dir[1], dir[2]);
                px[i] = disp[0];
                py[i] = disp[1];
                pz[i] = disp[2];
                crevice[i] = disp[3];
            }

            // Calcula normais reais de cada triangulo esculpido para relevo 3D ultra-nitido!
            for (int i = 0; i < vertexCount; i += 3) {
                float ax = px[i + 1] - px[i];
                float ay = py[i + 1] - py[i];
                float az = pz[i + 1] - pz[i];
                float bx = px[i + 2] - px[i];
                float by = py[i + 2] - py[i];
                float bz = pz[i + 2] - pz[i];

                float cx = ay * bz - az * by;
                float cy = az * bx - ax * bz;
                float cz = ax * by - ay * bx;
                float len = Mth.sqrt(cx * cx + cy * cy + cz * cz);
                if (len < 1e-6F) len = 1.0F;
                cx /= len; cy /= len; cz /= len;

                // Garante normal apontando para fora
                if (cx * px[i] + cy * py[i] + cz * pz[i] < 0.0F) {
                    cx = -cx; cy = -cy; cz = -cz;
                }
                for (int k = 0; k < 3; k++) {
                    nx[i + k] = cx;
                    ny[i + k] = cy;
                    nz[i + k] = cz;
                }
            }
        }

        private static void subdivide(float[] a, float[] b, float[] c, int depth, List<float[]> out) {
            if (depth == 0) {
                out.add(a);
                out.add(b);
                out.add(c);
                return;
            }
            float[] ab = norm(a[0] + b[0], a[1] + b[1], a[2] + b[2]);
            float[] bc = norm(b[0] + c[0], b[1] + c[1], b[2] + c[2]);
            float[] ca = norm(c[0] + a[0], c[1] + a[1], c[2] + a[2]);
            subdivide(a, ab, ca, depth - 1, out);
            subdivide(b, bc, ab, depth - 1, out);
            subdivide(c, ca, bc, depth - 1, out);
            subdivide(ab, bc, ca, depth - 1, out);
        }

        private static float[] sculptPoint(float dx, float dy, float dz) {
            // Relevo rochoso multi-oitava (FBM de cristas rochosas)
            float n1 = Mth.sin(dx * 3.2F + dy * 2.1F) * Mth.cos(dz * 3.4F - dx * 1.5F);
            float n2 = Mth.sin(dy * 6.5F - dz * 5.2F + 1.2F) * Mth.cos(dx * 6.1F + dy * 4.3F);
            float n3 = Mth.sin(dz * 11.4F + dx * 9.8F) * Mth.cos(dy * 10.7F - dz * 8.2F);
            float ridge = 1.0F - Math.abs(Mth.sin(dx * 5.1F + dy * 4.7F - dz * 5.6F));
            float r = 1.0F + n1 * 0.14F + n2 * 0.065F + n3 * 0.03F + (ridge - 0.5F) * 0.05F;

            // Esculpe crateras reais com fundo concavo e borda elevada!
            float creviceMask = Mth.clamp((0.22F - Math.abs(n2)) * 2.4F, 0.0F, 1.0F);
            for (float[] cr : CRATERS) {
                float dot = dx * cr[0] + dy * cr[1] + dz * cr[2];
                float dist = (float) Math.acos(Mth.clamp(dot, -1.0F, 1.0F));
                float crRad = cr[3];
                if (dist < crRad * 1.28F) {
                    float q = dist / crRad;
                    if (q < 1.0F) {
                        r -= (1.0F - q * q) * cr[4];
                        creviceMask = Math.max(creviceMask, (1.0F - q) * 0.85F);
                    } else {
                        // Borda levantada da cratera
                        float rim = 1.0F - (q - 1.0F) / 0.28F;
                        r += rim * rim * cr[4] * 0.34F;
                    }
                }
            }

            // Formato irregular alongado de asteroide real (nao esfera perfeita!)
            return new float[]{
                    dx * r * 1.18F,
                    dy * r * 0.86F,
                    dz * r * 1.06F,
                    creviceMask
            };
        }

        private static float[] norm(float x, float y, float z) {
            float l = Mth.sqrt(x * x + y * y + z * z);
            return new float[]{x / l, y / l, z / l};
        }
    }
}
