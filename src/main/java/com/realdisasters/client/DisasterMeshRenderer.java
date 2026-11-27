package com.realdisasters.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.realdisasters.RealDisastersMod;
import com.realdisasters.entity.DisasterEntity;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class DisasterMeshRenderer {
    private static final float TWO_PI = (float) (Math.PI * 2.0D);

    // Texturas HD procedurais com blur bilinear (.png.mcmeta)
    private static final ResourceLocation TEX_CLOUD_ATLAS =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/cloud_atlas.png");
    private static final ResourceLocation TEX_FIRE_ATLAS =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/fire_atlas.png");
    private static final ResourceLocation TEX_FUNNEL_VAPOR =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/funnel_vapor.png");
    private static final ResourceLocation TEX_TSUNAMI_WATER =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/tsunami_water.png");
    private static final ResourceLocation TEX_TSUNAMI_FOAM =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/tsunami_foam.png");
    private static final ResourceLocation TEX_METEOR_ROCK =
            new ResourceLocation(RealDisastersMod.MOD_ID, "textures/vfx/meteor_rock.png");

    // Malha 3D de alta definicao do asteroide (1.280 triangulos + crateras + UV triplanar)
    private static final AsteroidGeometry ASTEROID_MESH = new AsteroidGeometry();

    // Pools pre-alocados para billboards volumetricos com depth-sorting (zero alocacao por frame!)
    private static final int MAX_CLOUD_PUFFS = 2200;
    private static final int MAX_FIRE_PUFFS = 600;
    private static final Puff[] CLOUD_POOL = new Puff[MAX_CLOUD_PUFFS];
    private static final Puff[] FIRE_POOL = new Puff[MAX_FIRE_PUFFS];
    private static int cloudCount = 0;
    private static int fireCount = 0;

    static {
        for (int i = 0; i < MAX_CLOUD_PUFFS; i++) CLOUD_POOL[i] = new Puff();
        for (int i = 0; i < MAX_FIRE_PUFFS; i++) FIRE_POOL[i] = new Puff();
    }

    public static void renderAll(PoseStack poseStack, Camera camera, float partialTick) {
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

        Vec3 camPos = camera.getPosition();
        Vector3f leftVec = camera.getLeftVector();
        Vector3f upVec = camera.getUpVector();
        float rightX = -leftVec.x(), rightY = -leftVec.y(), rightZ = -leftVec.z();
        float upX = upVec.x(), upY = upVec.y(), upZ = upVec.z();

        // Direcao real do Sol no Minecraft para sombreamento volumetrico realista
        float sunAngle = mc.level.getSunAngle(partialTick);
        float sunX = -Mth.sin(sunAngle);
        float sunY = Mth.cos(sunAngle);
        float sunZ = 0.28F;
        float sunLen = Mth.sqrt(sunX * sunX + sunY * sunY + sunZ * sunZ);
        sunX /= sunLen;
        sunY /= sunLen;
        sunZ /= sunLen;
        float dayLight = Mth.clamp(sunY * 1.25F + 0.52F, 0.28F, 1.0F);

        cloudCount = 0;
        fireCount = 0;

        RenderSystem.enableDepthTest();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);

        // PASSO 1: Desenha superficies 3D texturizadas (Asteroide, Agua do Tsunami, Nucleo do Funil)
        // e enfileira todos os pufes volumetricos 3D (Nuvens, Espuma, Poeira, Fogo, Cinzas)
        for (DisasterEntity d : disasters) {
            float ex = (float) (Mth.lerp(partialTick, d.xo, d.getX()) - camPos.x);
            float ey = (float) (Mth.lerp(partialTick, d.yo, d.getY()) - camPos.y);
            float ez = (float) (Mth.lerp(partialTick, d.zo, d.getZ()) - camPos.z);
            float time = d.getAge() + partialTick;

            poseStack.pushPose();
            poseStack.translate(ex, ey, ez);
            Matrix4f localMat = poseStack.last().pose();

            switch (d.getDisasterType()) {
                case TORNADO -> renderTornadoAndQueueVolumes(localMat, d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case METEOR -> renderMeteorAndQueueVolumes(localMat, d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case TSUNAMI -> renderTsunamiAndQueueVolumes(localMat, d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case VOLCANO -> queueVolcanoVolumes(d, ex, ey, ez, time, sunX, sunY, sunZ, dayLight);
                case EARTHQUAKE -> queueEarthquakeVolumes(d, ex, ey, ez, time, dayLight);
                default -> {}
            }

            poseStack.popPose();
        }

        // PASSO 2: Desenha TODOS os pufes volumetricos (nuvens, espuma, poeira, fumaca, cinzas)
        // ordenados de tras para frente em 1 unico draw call ultra-otimizado!
        Matrix4f worldMat = poseStack.last().pose();
        if (cloudCount > 0) {
            Arrays.sort(CLOUD_POOL, 0, cloudCount, (a, b) -> Float.compare(b.distSq, a.distSq));
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_CLOUD_ATLAS);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            drawPuffBatch(worldMat, CLOUD_POOL, cloudCount, rightX, rightY, rightZ, upX, upY, upZ);
        }

        // PASSO 3: Desenha TODOS os pufes incandescentes de fogo/plasma em brilho aditivo!
        if (fireCount > 0) {
            Arrays.sort(FIRE_POOL, 0, fireCount, (a, b) -> Float.compare(b.distSq, a.distSq));
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_FIRE_ATLAS);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();
            drawPuffBatch(worldMat, FIRE_POOL, fireCount, rightX, rightY, rightZ, upX, upY, upZ);
        }

        // Restaura estado limpo do OpenGL
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    // =========================================================================
    // 1. TORNADO EF5 REALISTA — SUPERCELULA VOLUMETRICA + FUNIL TEXTURIZADO + DEBRIS
    // =========================================================================
    private static void renderTornadoAndQueueVolumes(Matrix4f localMat, DisasterEntity d,
                                                     float ex, float ey, float ez, float time,
                                                     float sunX, float sunY, float sunZ, float dayLight) {
        float lifeEnv = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 80.0F, 90.0F);
        float cloudEnv = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 40.0F, 95.0F);
        float flash = d.getFlash();
        int seed = d.getId() * 9173;

        float descent = Mth.clamp(d.getAge() / 68.0F, 0.0F, 1.0F);
        float retract = Mth.clamp((d.getMaxAge() - d.getAge()) / 85.0F, 0.0F, 1.0F);
        float reach = Math.min(descent, retract);

        // --- A) NUCLEO TEXTURIZADO DO FUNIL (vapor fibroso girando e subindo em espiral!) ---
        if (reach > 0.04F) {
            float bottomY = (1.0F - reach) * 56.0F;
            float topY = 63.0F;

            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_FUNNEL_VAPOR);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthMask(false);
            RenderSystem.disableCull();

            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            // Camada interna densa + camada externa de vapor suave
            renderTexturedFunnelTube(buf, localMat, time, bottomY, topY, 1.00F, 0.80F * lifeEnv, 0.052F, 0.036F, flash, sunX, sunZ, dayLight);
            renderTexturedFunnelTube(buf, localMat, time, bottomY, topY + 2.5F, 1.32F, 0.36F * lifeEnv, 0.038F, 0.026F, flash, sunX, sunZ, dayLight);
            BufferUploader.drawWithShader(buf.end());
        }

        // Ponto de origem do relampago interno na supercelula
        float boltX = Mth.sin(seed + (d.getAge() / 55) * 2.3F) * 24.0F;
        float boltY = 68.0F;
        float boltZ = Mth.cos(seed + (d.getAge() / 55) * 1.9F) * 24.0F;

        // --- B) SUPERCELULA VOLUMETRICA REAL (265 massas 3D fofas com topo iluminado e base escura!) ---
        // B1. Bigorna / Shelf Cloud gigante (Y = +66 a +102, raio ate 96 blocos!)
        final int anvilPuffs = 155;
        for (int i = 0; i < anvilPuffs; i++) {
            float h1 = hash(seed + i * 17 + 1);
            float h2 = hash(seed + i * 31 + 3);
            float h3 = hash(seed + i * 47 + 7);
            float h4 = hash(seed + i * 61 + 11);

            // Distribuicao natural em disco grosso espesso (3 camadas de altura sobrepostas)
            float radNorm = Mth.sqrt(h1);
            float rad = (12.0F + radNorm * 88.0F) * (0.55F + 0.45F * cloudEnv);
            // Rotacao diferencial realista: mais rapida perto do mesociclone, lenta na borda
            float spin = time * (0.0045F + (1.0F - radNorm) * 0.011F);
            float ang = h2 * TWO_PI + spin;

            float lx = Mth.cos(ang) * rad;
            float lz = Mth.sin(ang) * rad;
            // Espessura real de nuvem tempestuosa: base curva + torres cumulus no topo!
            float altNorm = h3; // 0 = barriga baixa, 1 = topo cumulus iluminado
            float ly = 64.0F + radNorm * 7.5F + altNorm * 28.0F + Mth.sin(ang * 3.0F + time * 0.02F) * 2.8F;

            float size = (19.0F + h4 * 23.0F) * (0.60F + 0.40F * cloudEnv);

            // Iluminacao 3D volumetrica realista (topo claro prateado, barriga escura azul-chumbo!)
            float sunSide = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.30F + 0.55F, 0.25F, 1.0F);
            float heightLight = 0.22F + altNorm * 0.62F + (1.0F - altNorm) * radNorm * 0.16F;
            float lum = Mth.clamp(heightLight * (0.68F + 0.42F * sunSide) * dayLight, 0.10F, 0.95F);

            // Leve tom azul-esverdeado real de granizo na barriga da supercelula!
            float stormTintR = Mth.lerp(altNorm, 0.82F, 0.98F);
            float stormTintG = Mth.lerp(altNorm, 0.92F, 1.00F);
            float stormTintB = Mth.lerp(altNorm, 1.02F, 1.04F);

            // Relampago ilumina pufes proximos de dentro para fora!
            float bDist = Mth.sqrt((lx - boltX) * (lx - boltX) + (ly - boltY) * (ly - boltY) + (lz - boltZ) * (lz - boltZ));
            float lGlow = flash * Mth.clamp(1.0F - bDist / 52.0F, 0.0F, 1.0F);

            float cr = Mth.clamp(lum * stormTintR + lGlow * 0.72F, 0.0F, 1.0F);
            float cg = Mth.clamp(lum * stormTintG + lGlow * 0.80F, 0.0F, 1.0F);
            float cb = Mth.clamp(lum * stormTintB + lGlow * 0.96F, 0.0F, 1.0F);
            float edgeFade = Mth.clamp((1.05F - radNorm) * 2.5F, 0.25F, 1.0F);
            float alpha = Mth.clamp((0.68F + (1.0F - altNorm) * 0.18F) * edgeFade * cloudEnv, 0.0F, 0.88F);

            float gentleRoll = (h4 - 0.5F) * 0.55F + Mth.sin(time * 0.015F + i) * 0.10F;
            addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.28F, size * 0.86F, gentleRoll,
                    cr, cg, cb, alpha, i & 3, (i & 4) != 0);
        }

        // B2. Wall Cloud rebaixada & Bandas de Entrada em Espiral (Y = +53 a +69, girando!)
        final int wallPuffs = 110;
        for (int i = 0; i < wallPuffs; i++) {
            float frac = (float) i / wallPuffs;
            int arm = i % 3;
            float h1 = hash(seed + i * 29 + 101);
            float h2 = hash(seed + i * 53 + 211);

            float rFrac = frac;
            float rad = (8.0F + rFrac * 38.0F) * (0.50F + 0.50F * cloudEnv);
            // Espiral logaritmica alimentando o centro do tornado!
            float spiralAng = arm * (TWO_PI / 3.0F) + rFrac * 3.8F - time * (0.024F + (1.0F - rFrac) * 0.022F) + (h1 - 0.5F) * 0.65F;

            float lx = Mth.cos(spiralAng) * rad;
            float lz = Mth.sin(spiralAng) * rad;
            float ly = 54.0F + rFrac * 12.5F + (h2 - 0.5F) * 6.5F;
            float size = (11.5F + rFrac * 12.5F + h1 * 5.0F) * (0.55F + 0.45F * cloudEnv);

            float bDist = Mth.sqrt((lx - boltX) * (lx - boltX) + (ly - boltY) * (ly - boltY) + (lz - boltZ) * (lz - boltZ));
            float lGlow = flash * Mth.clamp(1.0F - bDist / 46.0F, 0.0F, 1.0F);

            float baseLum = (0.17F + rFrac * 0.14F + h2 * 0.08F) * dayLight;
            float cr = Mth.clamp(baseLum * 0.84F + lGlow * 0.72F, 0.0F, 1.0F);
            float cg = Mth.clamp(baseLum * 0.94F + lGlow * 0.80F, 0.0F, 1.0F);
            float cb = Mth.clamp(baseLum * 1.02F + lGlow * 0.96F, 0.0F, 1.0F);
            float alpha = Mth.clamp(0.76F * cloudEnv, 0.0F, 0.86F);

            addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.20F, size * 0.82F,
                    (h1 - 0.5F) * 0.60F, cr, cg, cb, alpha, (i + 1) & 3, (i & 2) != 0);
        }

        // --- C) VOLUMES GIRANDO AO REDOR DO FUNIL + COLAR SUPERIOR + NUVEM DE POEIRA NA BASE ---
        if (reach > 0.05F) {
            float bottomY = (1.0F - reach) * 56.0F;
            float topY = 61.0F;

            // C1. 125 pufes de vapor/condensacao subindo em espiral rapida ao redor do funil curvo!
            final int funnelPuffs = 125;
            for (int i = 0; i < funnelPuffs; i++) {
                float h1 = hash(seed + i * 37 + 409);
                float h2 = hash(seed + i * 71 + 503);

                // Ciclo continuo de subida de cada pufe ao longo do funil (0 -> 1)
                float h = (h1 + time * (0.0085F + (i % 5) * 0.0014F)) % 1.0F;
                float ly = Mth.lerp(h, bottomY, topY);
                float sx = funnelSpineX(h, time);
                float sz = funnelSpineZ(h, time);

                float profR = funnelProfileRadius(h);
                float orbitR = profR * (0.72F + h2 * 0.62F);
                float ang = (i * 1.618F) + h * 9.5F - time * (0.24F - h * 0.13F);

                float lx = sx + Mth.cos(ang) * orbitR;
                float lz = sz + Mth.sin(ang) * orbitR;

                float size = (3.8F + profR * 0.52F) * (0.78F + h2 * 0.42F);
                float sunRim = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.30F + 0.72F, 0.42F, 1.12F);
                float lum = Mth.clamp((0.36F + (1.0F - h) * 0.16F) * sunRim * dayLight, 0.14F, 0.85F);
                float lGlow = flash * h * 0.58F;

                // Mais escuro e denso no topo (emendando na wall cloud), levemente empoeirado perto do chao
                float dirtMix = Mth.clamp(1.0F - h * 4.5F, 0.0F, 1.0F);
                float cr = Mth.clamp(Mth.lerp(dirtMix, lum * 0.90F, lum * 1.08F) + lGlow * 0.70F, 0.0F, 1.0F);
                float cg = Mth.clamp(Mth.lerp(dirtMix, lum * 0.95F, lum * 0.96F) + lGlow * 0.78F, 0.0F, 1.0F);
                float cb = Mth.clamp(Mth.lerp(dirtMix, lum * 1.00F, lum * 0.82F) + lGlow * 0.94F, 0.0F, 1.0F);

                float fadeEnds = Mth.clamp(h * 6.0F, 0.18F, 1.0F) * Mth.clamp((1.0F - h) * 5.0F, 0.30F, 1.0F);
                float alpha = Mth.clamp(0.46F * fadeEnds * lifeEnv, 0.0F, 0.72F);

                addCloudPuff(ex + lx, ey + ly, ez + lz, size, size * 0.92F,
                        time * 0.12F + i, cr, cg, cb, alpha, i & 3, (i & 1) != 0);
            }

            // C2. NUVEM DENSA DE DETRITOS E POEIRA FERVILHANDO NO SOLO (base real de EF5!)
            if (reach > 0.65F) {
                float dustEnv = Mth.clamp((reach - 0.65F) / 0.35F, 0.0F, 1.0F) * lifeEnv;
                final int debrisPuffs = 82;
                for (int i = 0; i < debrisPuffs; i++) {
                    float h1 = hash(seed + i * 43 + 811);
                    float h2 = hash(seed + i * 83 + 907);
                    float cycle = (h1 + time * 0.022F) % 1.0F;

                    float ang = h2 * TWO_PI - time * (0.28F - cycle * 0.14F);
                    float rad = 3.2F + cycle * 19.5F + h1 * 4.0F;
                    float lx = funnelSpineX(0.03F, time) + Mth.cos(ang) * rad;
                    float lz = funnelSpineZ(0.03F, time) + Mth.sin(ang) * rad;
                    float ly = 0.8F + cycle * 14.5F + Mth.sin(ang * 2.0F + time * 0.2F) * 1.8F;

                    float size = (5.0F + cycle * 9.5F) * (0.75F + h2 * 0.45F);
                    float sunRim = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.26F + 0.75F, 0.45F, 1.10F);

                    // Cor realista de terra, grama e entulho pulverizado!
                    float cr = Mth.clamp(0.38F * sunRim * dayLight, 0.08F, 0.72F);
                    float cg = Mth.clamp(0.33F * sunRim * dayLight, 0.07F, 0.66F);
                    float cb = Mth.clamp(0.28F * sunRim * dayLight, 0.06F, 0.58F);
                    float alpha = Mth.clamp((1.0F - cycle) * 0.68F * dustEnv, 0.0F, 0.78F);

                    addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.15F, size * 0.90F,
                            time * 0.16F * ((i & 1) == 0 ? 1.0F : -1.0F) + i, cr, cg, cb, alpha, (i + 2) & 3, (i & 2) != 0);
                }

                // C3. 40 pequenos pedacos escuros de detritos girando em alta velocidade em volta do funil!
                for (int i = 0; i < 40; i++) {
                    float h1 = hash(seed + i * 97 + 1201);
                    float h2 = hash(seed + i * 59 + 1307);
                    float h = (h1 + time * 0.016F) % 0.78F;
                    float ly = 2.0F + h * 48.0F;
                    float orbitR = funnelProfileRadius(h) * (1.25F + h2 * 1.10F);
                    float ang = h2 * TWO_PI - time * (0.36F - h * 0.15F);
                    float lx = funnelSpineX(h, time) + Mth.cos(ang) * orbitR;
                    float lz = funnelSpineZ(h, time) + Mth.sin(ang) * orbitR;
                    float dSize = 0.65F + h1 * 0.95F;
                    addCloudPuff(ex + lx, ey + ly, ez + lz, dSize, dSize * 0.65F,
                            time * 0.45F + i, 0.14F * dayLight, 0.12F * dayLight, 0.10F * dayLight,
                            0.85F * dustEnv, i & 3, false);
                }
            }
        }
    }

    private static void renderTexturedFunnelTube(BufferBuilder buf, Matrix4f mat, float time,
                                                 float bottomY, float topY, float radMult, float baseAlpha,
                                                 float uSpeed, float vSpeed, float flash,
                                                 float sunX, float sunZ, float dayLight) {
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

            float r0 = funnelProfileRadius(h0) * radMult;
            float r1 = funnelProfileRadius(h1) * radMult;

            // Fades suaves no topo (some dentro da wall cloud) e na base (some dentro da poeira)
            float env0 = Mth.clamp(h0 * 6.5F, 0.15F, 1.0F) * Mth.clamp((1.0F - h0) * 4.5F, 0.0F, 1.0F);
            float env1 = Mth.clamp(h1 * 6.5F, 0.15F, 1.0F) * Mth.clamp((1.0F - h1) * 4.5F, 0.0F, 1.0F);

            float v0 = h0 * 2.6F - time * vSpeed;
            float v1 = h1 * 2.6F - time * vSpeed;

            for (int s = 0; s < segs; s++) {
                float u0 = (float) s / segs * 2.5F - time * uSpeed;
                float u1 = (float) (s + 1) / segs * 2.5F - time * uSpeed;
                float a0 = (float) s / segs * TWO_PI;
                float a1 = (float) (s + 1) / segs * TWO_PI;

                emitFunnelTexVert(buf, mat, cx0, y0, cz0, r0, a0, u0, v0, h0, baseAlpha * env0, flash, sunX, sunZ, dayLight, time);
                emitFunnelTexVert(buf, mat, cx1, y1, cz1, r1, a0, u0, v1, h1, baseAlpha * env1, flash, sunX, sunZ, dayLight, time);
                emitFunnelTexVert(buf, mat, cx1, y1, cz1, r1, a1, u1, v1, h1, baseAlpha * env1, flash, sunX, sunZ, dayLight, time);
                emitFunnelTexVert(buf, mat, cx0, y0, cz0, r0, a1, u1, v0, h0, baseAlpha * env0, flash, sunX, sunZ, dayLight, time);
            }
        }
    }

    private static void emitFunnelTexVert(BufferBuilder buf, Matrix4f mat,
                                          float cx, float y, float cz, float rad, float angle,
                                          float u, float v, float h, float alpha,
                                          float flash, float sunX, float sunZ, float dayLight, float time) {
        float ca = Mth.cos(angle);
        float sa = Mth.sin(angle);
        float wob = 1.0F + 0.075F * Mth.sin(angle * 3.0F + h * 9.0F - time * 0.24F);
        float x = cx + ca * rad * wob;
        float z = cz + sa * rad * wob;

        float sunRim = Mth.clamp((ca * sunX + sa * sunZ) * 0.32F + 0.68F, 0.34F, 1.15F);
        float lum = (0.34F + (1.0F - h) * 0.16F) * sunRim * dayLight;
        float lGlow = flash * h * 0.62F;

        float r = Mth.clamp(lum * 0.88F + lGlow * 0.72F, 0.0F, 1.0F);
        float g = Mth.clamp(lum * 0.93F + lGlow * 0.80F, 0.0F, 1.0F);
        float b = Mth.clamp(lum * 0.98F + lGlow * 0.96F, 0.0F, 1.0F);

        buf.vertex(mat, x, y, z).uv(u, v).color(r, g, b, Mth.clamp(alpha, 0.0F, 0.92F)).endVertex();
    }

    private static float funnelSpineX(float h, float time) {
        return Mth.sin(h * 3.0F - time * 0.075F) * 5.0F * Mth.sin(h * (float) Math.PI)
                + Mth.cos(h * 5.2F + time * 0.055F) * 1.4F * h;
    }

    private static float funnelSpineZ(float h, float time) {
        return Mth.cos(h * 2.7F - time * 0.068F) * 5.0F * Mth.sin(h * (float) Math.PI)
                + Mth.sin(h * 4.8F - time * 0.050F) * 1.4F * h;
    }

    private static float funnelProfileRadius(float h) {
        float base = 3.4F + 9.2F * (float) Math.pow(h, 1.35D);
        float flare = (float) Math.pow(Math.max(0.0F, h - 0.55F) / 0.45F, 2.2D) * 17.5F;
        return base + flare;
    }

    // =========================================================================
    // 2. TSUNAMI REALISTA — AGUA OCEANICA HD + ESPUMA ROLANDO + 240 VOLUMES DE SPRAY
    // =========================================================================
    private static void renderTsunamiAndQueueVolumes(Matrix4f localMat, DisasterEntity d,
                                                     float ex, float ey, float ez, float time,
                                                     float sunX, float sunY, float sunZ, float dayLight) {
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 26.0F, 45.0F);
        if (env <= 0.02F) return;

        float fx = d.getDirX();
        float fz = d.getDirZ();
        float rx = -fz;
        float rz = fx;
        int seed = d.getId() * 4421;

        final int spanSlices = 28;
        final int profileSteps = 18;
        final float halfWidth = 42.0F;
        final float maxH = 23.0F * env;

        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();

        // --- A) CORPO PESADO DE AGUA OCEANICA TEXTURIZADA (TSUNAMI REAL, NAO PLASTICO!) ---
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, TEX_TSUNAMI_WATER);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(true); // Profundidade real para parecer agua densa e pesada!
        RenderSystem.disableCull();

        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int s = 0; s < spanSlices; s++) {
            float u0 = -1.0F + 2.0F * s / spanSlices;
            float u1 = -1.0F + 2.0F * (s + 1) / spanSlices;
            for (int p = 0; p < profileSteps; p++) {
                float v0 = (float) p / profileSteps;
                float v1 = (float) (p + 1) / profileSteps;
                emitTsunamiBodyVert(buf, localMat, u0, v0, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiBodyVert(buf, localMat, u1, v0, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiBodyVert(buf, localMat, u1, v1, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
                emitTsunamiBodyVert(buf, localMat, u0, v1, halfWidth, maxH, time, fx, fz, rx, rz, sunX, sunY, sunZ, dayLight, env);
            }
        }
        BufferUploader.drawWithShader(buf.end());

        // --- B) CAMADA DE RENDA DE ESPUMA MARINHA CORRENDO NA CRISTA E NAS COSTAS DA ONDA ---
        RenderSystem.setShaderTexture(0, TEX_TSUNAMI_FOAM);
        RenderSystem.depthMask(false);
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
        for (int s = 0; s < spanSlices; s++) {
            float u0 = -1.0F + 2.0F * s / spanSlices;
            float u1 = -1.0F + 2.0F * (s + 1) / spanSlices;
            for (int p = 0; p < profileSteps; p++) {
                float v0 = (float) p / profileSteps;
                float v1 = (float) (p + 1) / profileSteps;
                emitTsunamiFoamLayerVert(buf, localMat, u0, v0, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
                emitTsunamiFoamLayerVert(buf, localMat, u1, v0, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
                emitTsunamiFoamLayerVert(buf, localMat, u1, v1, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
                emitTsunamiFoamLayerVert(buf, localMat, u0, v1, halfWidth, maxH, time, fx, fz, rx, rz, dayLight, env);
            }
        }
        BufferUploader.drawWithShader(buf.end());

        // --- C) 240 PUFES VOLUMETRICOS 3D DE ESPUMA BRANCA, ROLO FRONTAL E NEVOA MARINHA! ---
        // C1. 115 pufes de espuma estourando na crista curvada
        for (int i = 0; i < 115; i++) {
            float h1 = hash(seed + i * 23 + 11);
            float h2 = hash(seed + i * 41 + 29);
            float spanU = -0.92F + 1.84F * ((float) i / 114.0F) + (h1 - 0.5F) * 0.05F;
            float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.90F, 0.0F, 1.0F));
            float crestH = tsunamiHeightAt(spanU, maxH, time);

            float cycle = (h2 + time * 0.065F) % 1.0F;
            float lat = spanU * halfWidth;
            // Espuma nasce no topo da crista, joga para frente e cai quebrando!
            float fwd = 6.2F + cycle * 4.5F + (h1 - 0.5F) * 2.2F;
            float ly = crestH * 0.96F - cycle * cycle * 5.8F + Mth.sin(cycle * (float) Math.PI) * 1.8F;
            float size = (3.4F + cycle * 4.2F + h1 * 2.0F) * (0.55F + 0.45F * edge);

            float lgt = 0.80F + 0.20F * dayLight;
            float alpha = Mth.clamp(Mth.sin(cycle * (float) Math.PI) * 0.88F * edge * env, 0.0F, 0.90F);
            addCloudPuff(ex + rx * lat + fx * fwd, ey + Math.max(0.5F, ly), ez + rz * lat + fz * fwd,
                    size * 1.15F, size * 0.95F, time * 0.22F + i,
                    0.88F * lgt, 0.95F * lgt, 0.99F * lgt, alpha, i & 3, (i & 1) != 0);
        }

        // C2. 90 pufes espessos no rolo frontal turbulento ("turbulent bore") batendo no terreno!
        for (int i = 0; i < 90; i++) {
            float h1 = hash(seed + i * 31 + 313);
            float h2 = hash(seed + i * 67 + 419);
            float spanU = -0.94F + 1.88F * ((float) i / 89.0F) + (h1 - 0.5F) * 0.06F;
            float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.88F, 0.0F, 1.0F));

            float cycle = (h2 + time * 0.055F) % 1.0F;
            float lat = spanU * halfWidth;
            float fwd = 4.5F + (1.0F - cycle) * 7.2F + (h1 - 0.5F) * 2.5F;
            float ly = 1.2F + Mth.sin(cycle * (float) Math.PI) * 4.6F + h1 * 2.0F;
            float size = (4.8F + h2 * 4.8F) * (0.55F + 0.45F * edge);

            float lgt = 0.76F + 0.24F * dayLight;
            float alpha = Mth.clamp(Mth.sin(cycle * (float) Math.PI) * 0.86F * edge * env, 0.0F, 0.88F);
            // Espuma da base levemente misturada com agua turva/areia para realismo absoluto!
            addCloudPuff(ex + rx * lat + fx * fwd, ey + ly, ez + rz * lat + fz * fwd,
                    size * 1.25F, size * 0.92F, -time * 0.26F + i,
                    0.78F * lgt, 0.89F * lgt, 0.93F * lgt, alpha, (i + 1) & 3, (i & 2) != 0);
        }

        // C3. 35 nuvens altas de nevoa/spray sopradas pelo vento no topo da muralha!
        for (int i = 0; i < 35; i++) {
            float h1 = hash(seed + i * 53 + 701);
            float h2 = hash(seed + i * 89 + 809);
            float spanU = -0.82F + 1.64F * h1;
            float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.90F, 0.0F, 1.0F));
            float cycle = (h2 + time * 0.032F) % 1.0F;
            float lat = spanU * halfWidth;
            float fwd = 5.5F - cycle * 12.0F;
            float ly = tsunamiHeightAt(spanU, maxH, time) + 1.5F + cycle * 7.5F;
            float size = 6.5F + cycle * 7.5F;
            float lgt = 0.82F + 0.18F * dayLight;
            float alpha = Mth.sin(cycle * (float) Math.PI) * 0.32F * edge * env;
            addCloudPuff(ex + rx * lat + fx * fwd, ey + ly, ez + rz * lat + fz * fwd,
                    size * 1.35F, size * 0.85F, (h1 - 0.5F) * 0.4F,
                    0.86F * lgt, 0.94F * lgt, 0.98F * lgt, alpha, (i + 2) & 3, false);
        }
    }

    private static float tsunamiHeightAt(float spanU, float maxH, float time) {
        float edge = Mth.sqrt(Mth.clamp(1.0F - spanU * spanU * 0.92F, 0.0F, 1.0F));
        float undul = 1.0F + 0.11F * Mth.sin(spanU * 4.2F + time * 0.14F)
                + 0.06F * Mth.cos(spanU * 8.8F - time * 0.20F);
        return maxH * edge * undul;
    }

    private static void tsunamiProfilePoint(float spanU, float profV, float maxH, float time, float[] outFH) {
        float localH = tsunamiHeightAt(spanU, maxH, time);
        float forward;
        float height;
        if (profV < 0.38F) {
            float t = profV / 0.38F;
            float ang = t * (float) (Math.PI * 0.92D);
            // Face concava pesada curvando em tubo na crista
            forward = 4.6F - Mth.sin(ang) * 5.6F + (t * t) * 8.2F;
            height = (1.0F - Mth.cos(ang * 0.56F)) * localH * 1.03F;
        } else {
            float t = (profV - 0.38F) / 0.62F;
            forward = 7.2F - t * 40.0F;
            float swellBack = Mth.sin(t * 10.5F - time * 0.25F + spanU * 3.0F) * 0.65F * (1.0F - t);
            height = localH * (float) Math.pow(1.0F - t, 1.38D) + swellBack;
        }
        float ripple = Mth.sin(spanU * 13.0F + profV * 11.0F - time * 0.38F) * 0.36F;
        outFH[0] = forward;
        outFH[1] = Math.max(-0.8F, height + ripple);
    }

    private static void emitTsunamiBodyVert(BufferBuilder buf, Matrix4f mat,
                                            float spanU, float profV, float halfW, float maxH, float time,
                                            float fx, float fz, float rx, float rz,
                                            float sunX, float sunY, float sunZ, float dayLight, float env) {
        float[] fh = new float[2];
        tsunamiProfilePoint(spanU, profV, maxH, time, fh);
        float[] fh2 = new float[2];
        tsunamiProfilePoint(spanU, Math.min(1.0F, profV + 0.02F), maxH, time, fh2);

        // Normal real da superficie da onda para brilho especular do Sol e sombra no tubo!
        float df = fh2[0] - fh[0];
        float dh = fh2[1] - fh[1];
        float nF = dh;
        float nY = -df;
        float nLen = Mth.sqrt(nF * nF + nY * nY);
        if (nLen > 1e-4F) { nF /= nLen; nY /= nLen; }
        float nx = fx * nF;
        float nz = fz * nF;

        float lat = spanU * halfW;
        float x = rx * lat + fx * fh[0];
        float z = rz * lat + fz * fh[0];

        float sunDot = Mth.clamp(nx * sunX + nY * sunY + nz * sunZ, -0.4F, 1.0F);
        float diffuse = 0.42F + Math.max(0.0F, sunDot) * 0.68F;
        // Sombra profunda dentro da concavidade da onda + brilho turquesa na crista fina!
        float barrelShadow = (profV > 0.06F && profV < 0.28F) ? 0.68F : 1.0F;
        float crestTranslucency = Mth.clamp(1.0F - Math.abs(profV - 0.35F) * 4.5F, 0.0F, 1.0F);
        float spec = (float) Math.pow(Math.max(0.0F, sunDot), 7.0D) * 0.42F;

        float r = Mth.clamp((0.42F + 0.38F * crestTranslucency) * diffuse * barrelShadow * dayLight + spec, 0.0F, 1.0F);
        float g = Mth.clamp((0.72F + 0.45F * crestTranslucency) * diffuse * barrelShadow * dayLight + spec, 0.0F, 1.0F);
        float b = Mth.clamp((0.80F + 0.32F * crestTranslucency) * diffuse * barrelShadow * dayLight + spec, 0.0F, 1.0F);

        float edgeFade = Mth.clamp((1.0F - Math.abs(spanU)) * 5.0F, 0.0F, 1.0F);
        float tailFade = profV > 0.78F ? (1.0F - profV) / 0.22F : 1.0F;
        float alpha = Mth.clamp((0.96F - 0.10F * crestTranslucency) * edgeFade * tailFade * env, 0.0F, 0.98F);

        // UV rolando para cima na frente da onda e para tras no dorso!
        float texU = spanU * 5.2F;
        float texV = profV * 4.4F - time * 0.042F;

        buf.vertex(mat, x, fh[1], z).uv(texU, texV).color(r, g, b, alpha).endVertex();
    }

    private static void emitTsunamiFoamLayerVert(BufferBuilder buf, Matrix4f mat,
                                                 float spanU, float profV, float halfW, float maxH, float time,
                                                 float fx, float fz, float rx, float rz, float dayLight, float env) {
        float[] fh = new float[2];
        tsunamiProfilePoint(spanU, profV, maxH, time, fh);
        float lat = spanU * halfW;
        float x = rx * lat + fx * (fh[0] + 0.24F);
        float z = rz * lat + fz * (fh[0] + 0.24F);
        float y = fh[1] + 0.22F;

        // Espuma concentrada na crista quebrando, na base batendo e escorrendo pelas costas!
        float crestFoam = Mth.clamp(1.0F - Math.abs(profV - 0.37F) * 4.2F, 0.0F, 1.0F);
        float toeFoam = Mth.clamp(1.0F - profV * 6.5F, 0.0F, 1.0F);
        float backStreaks = (profV > 0.38F) ? (1.0F - (profV - 0.38F) / 0.62F) * 0.58F : 0.0F;
        float edgeFade = Mth.clamp((1.0F - Math.abs(spanU)) * 4.5F, 0.0F, 1.0F);

        float alpha = Mth.clamp(Math.max(Math.max(crestFoam, toeFoam), backStreaks) * 0.92F * edgeFade * env, 0.0F, 0.95F);
        float lgt = 0.80F + 0.20F * dayLight;

        float texU = spanU * 6.4F;
        float texV = profV * 5.5F - time * 0.068F;

        buf.vertex(mat, x, y, z).uv(texU, texV).color(0.92F * lgt, 0.97F * lgt, 1.0F * lgt, alpha).endVertex();
    }

    // =========================================================================
    // 3. METEORO 3D TEXTURIZADO + RASTRO VOLUMETRICO CHELYABINSK + COGUMELO 3D
    // =========================================================================
    private static void renderMeteorAndQueueVolumes(Matrix4f localMat, DisasterEntity d,
                                                    float ex, float ey, float ez, float time,
                                                    float sunX, float sunY, float sunZ, float dayLight) {
        int seed = d.getId() * 6131;

        if (d.getPhase() == 0) {
            Vec3 vel = d.getDeltaMovement();
            if (vel.lengthSqr() < 0.001D) vel = d.getTargetPos().subtract(d.position());
            if (vel.lengthSqr() < 0.001D) vel = new Vec3(0.0D, -1.0D, 0.0D);
            vel = vel.normalize();
            float vx = (float) vel.x, vy = (float) vel.y, vz = (float) vel.z;

            // --- A) ASTEROIDE 3D TEXTURIZADO COM ROCHA REAL + CRATERAS + FRENTE INCANDESCENTE ---
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, TEX_METEOR_ROCK);
            RenderSystem.disableBlend();
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();

            float scale = 5.8F;
            float rotY = time * 0.11F;
            float rotX = time * 0.075F;
            float cy = Mth.cos(rotY), sy = Mth.sin(rotY);
            float cx = Mth.cos(rotX), sx = Mth.sin(rotX);

            Tesselator tess = Tesselator.getInstance();
            BufferBuilder buf = tess.getBuilder();
            buf.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
            int n = ASTEROID_MESH.vertexCount;
            for (int i = 0; i < n; i++) {
                float ox = ASTEROID_MESH.px[i] * scale;
                float oy = ASTEROID_MESH.py[i] * scale;
                float oz = ASTEROID_MESH.pz[i] * scale;
                float ry1 = oy * cx - oz * sx;
                float rz1 = oy * sx + oz * cx;
                float rx = ox * cy + rz1 * sy;
                float rz = -ox * sy + rz1 * cy;

                float onx = ASTEROID_MESH.nx[i], ony = ASTEROID_MESH.ny[i], onz = ASTEROID_MESH.nz[i];
                float nry1 = ony * cx - onz * sx;
                float nrz1 = ony * sx + onz * cx;
                float nrx = onx * cy + nrz1 * sy;
                float nrz = -onx * sy + nrz1 * cy;

                float ramDot = nrx * vx + nry1 * vy + nrz * vz;
                float frontHeat = Mth.clamp((ramDot - 0.04F) * 1.25F, 0.0F, 1.0F);
                float fissure = ASTEROID_MESH.crevice[i];

                float sunDot = Mth.clamp(nrx * sunX + nry1 * sunY + nrz * sunZ, 0.0F, 1.0F);
                float rockL = (0.34F + 0.78F * sunDot) * dayLight + 0.35F * frontHeat;

                float r = Mth.clamp(rockL, 0.0F, 1.0F);
                float g = Mth.clamp(rockL * 0.94F, 0.0F, 1.0F);
                float b = Mth.clamp(rockL * 0.90F, 0.0F, 1.0F);

                float heat = Mth.clamp(frontHeat * 1.20F + fissure * (0.48F + 0.55F * frontHeat), 0.0F, 1.0F);
                if (heat > 0.14F) {
                    float h2 = heat * heat;
                    r = Mth.clamp(r + heat * 1.25F, 0.0F, 1.0F);
                    g = Mth.clamp(g + h2 * 1.00F, 0.0F, 1.0F);
                    b = Mth.clamp(b + h2 * heat * 0.85F, 0.0F, 1.0F);
                }

                buf.vertex(localMat, rx, ry1, rz)
                        .uv(ASTEROID_MESH.uvU[i], ASTEROID_MESH.uvV[i])
                        .color(r, g, b, 1.0F).endVertex();
            }
            BufferUploader.drawWithShader(buf.end());

            // --- B) VOLUMES DE PLASMA INCANDESCENTE ENVOLVENDO O NARIZ E CAUDA (ADITIVO!) ---
            for (int i = 0; i < 65; i++) {
                float frac = (float) i / 64.0F;
                float h1 = hash(seed + i * 29 + 7);
                float h2 = hash(seed + i * 53 + 13);
                float backDist = -3.8F + frac * 42.0F;
                float jitter = (0.8F + frac * 4.5F);
                float jx = (h1 - 0.5F) * jitter;
                float jy = (h2 - 0.5F) * jitter;
                float jz = (hash(seed + i * 71) - 0.5F) * jitter;

                float px = ex - vx * backDist + jx;
                float py = ey - vy * backDist + jy;
                float pz = ez - vz * backDist + jz;

                float size = (8.8F - frac * 2.5F) * (0.82F + h1 * 0.36F);
                float r = 1.0F;
                float g = Mth.clamp(1.05F - frac * 1.05F, 0.18F, 1.0F);
                float b = Mth.clamp(0.95F - frac * 2.2F, 0.04F, 0.95F);
                float a = Mth.clamp((1.0F - frac) * 0.78F, 0.0F, 0.85F);

                addFirePuff(px, py, pz, size, size, time * 0.25F + i, r, g, b, a, i & 3, (i & 1) != 0);
            }

            // --- C) RASTRO VOLUMETRICO ESPESSO DE FUMACA CRUZANDO O CEU (IGUAL CHELYABINSK!) ---
            for (int i = 0; i < 95; i++) {
                float frac = (float) i / 94.0F;
                float h1 = hash(seed + i * 37 + 211);
                float h2 = hash(seed + i * 61 + 307);
                float backDist = 6.5F + frac * 98.0F;
                float spread = 1.6F + frac * 11.5F;

                float px = ex - vx * backDist + (h1 - 0.5F) * spread;
                float py = ey - vy * backDist + (h2 - 0.5F) * spread + frac * 4.5F;
                float pz = ez - vz * backDist + (hash(seed + i * 83) - 0.5F) * spread;

                float size = (4.8F + frac * 12.5F) * (0.80F + h1 * 0.40F);
                float warmGlow = Mth.clamp(1.0F - frac * 3.2F, 0.0F, 1.0F);
                float baseLum = (0.58F + 0.28F * (1.0F - frac)) * dayLight;
                float cr = Mth.clamp(baseLum + warmGlow * 0.48F, 0.0F, 1.0F);
                float cg = Mth.clamp(baseLum * 0.96F + warmGlow * 0.20F, 0.0F, 1.0F);
                float cb = Mth.clamp(baseLum * 0.94F + warmGlow * 0.04F, 0.0F, 1.0F);
                float alpha = Mth.clamp((1.0F - frac * 0.88F) * 0.68F, 0.0F, 0.78F);

                addCloudPuff(px, py, pz, size, size, (h2 - 0.5F) * 1.2F + time * 0.02F,
                        cr, cg, cb, alpha, i & 3, (i & 2) != 0);
            }
        } else {
            // --- POS-IMPACTO: BOLA DE FOGO VOLUMETRICA + COGUMELO DE FUMACA 3D + ANEL MACH ---
            int since = d.getAge() - d.getImpactTick();
            float t = Math.max(0.0F, since + (time - d.getAge()));
            if (t > 125.0F) return;

            float p = Mth.clamp(t / 125.0F, 0.0F, 1.0F);

            // 1. Bola de fogo e nuvem incandescente subindo (aditivo)
            if (t < 75.0F) {
                float fp = t / 75.0F;
                for (int i = 0; i < 64; i++) {
                    float h1 = hash(seed + i * 23 + 17);
                    float h2 = hash(seed + i * 47 + 43);
                    float ang = h1 * TWO_PI;
                    float rad = Mth.sqrt(h2) * (6.0F + fp * 22.0F);
                    float ly = 2.0F + fp * 34.0F + (hash(seed + i * 79) - 0.35F) * (10.0F + fp * 14.0F);
                    float size = (9.0F + fp * 14.0F) * (0.75F + h1 * 0.5F);
                    float a = (1.0F - fp) * (1.0F - fp) * 0.72F;
                    addFirePuff(ex + Mth.cos(ang) * rad, ey + ly, ez + Mth.sin(ang) * rad,
                            size, size, time * 0.08F + i,
                            1.0F, Mth.clamp(0.92F - fp * 0.72F, 0.14F, 1.0F),
                            Mth.clamp(0.75F - fp * 1.4F, 0.02F, 0.75F), a, i & 3, (i & 1) != 0);
                }
            }

            // 2. Cogumelo volumetrico de fumaca + onda de poeira terrestre!
            float stemHeight = 8.0F + p * 68.0F;
            for (int i = 0; i < 120; i++) {
                float h1 = hash(seed + i * 31 + 509);
                float h2 = hash(seed + i * 67 + 613);
                float ang = h1 * TWO_PI + time * 0.015F;

                float lx, ly, lz, size;
                if (i < 42) {
                    // Tronco do cogumelo subindo
                    float f = (float) i / 42.0F;
                    float r = 4.0F + f * 7.5F + h2 * 4.5F;
                    lx = Mth.cos(ang) * r;
                    lz = Mth.sin(ang) * r;
                    ly = 2.0F + f * stemHeight;
                    size = 8.5F + f * 7.5F;
                } else if (i < 88) {
                    // Copa toroidal do cogumelo expandindo no topo!
                    float r = (6.0F + Mth.sqrt(h2) * (12.0F + p * 26.0F));
                    lx = Mth.cos(ang) * r;
                    lz = Mth.sin(ang) * r;
                    ly = stemHeight + (hash(seed + i * 89) - 0.45F) * (12.0F + p * 12.0F);
                    size = 11.0F + p * 14.0F + h1 * 5.0F;
                } else {
                    // Anel de choque de poeira correndo pelo chao (Base Surge!)
                    float r = 10.0F + p * 64.0F + (h2 - 0.5F) * 8.0F;
                    lx = Mth.cos(ang) * r;
                    lz = Mth.sin(ang) * r;
                    ly = 2.5F + h2 * 8.0F;
                    size = 8.0F + p * 12.0F;
                }

                float ember = Mth.clamp(1.0F - p * 2.1F, 0.0F, 1.0F);
                float baseL = (0.24F + h2 * 0.14F) * dayLight;
                float cr = Mth.clamp(baseL + ember * 0.52F, 0.0F, 1.0F);
                float cg = Mth.clamp(baseL * 0.92F + ember * 0.18F, 0.0F, 1.0F);
                float cb = Mth.clamp(baseL * 0.86F + ember * 0.04F, 0.0F, 1.0F);
                float a = (1.0F - p * p) * 0.74F;

                addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.15F, size * 0.92F,
                        (h1 - 0.5F) * 0.8F, cr, cg, cb, a, i & 3, (i & 2) != 0);
            }

            // 3. Anel condensado da onda de choque supersonica (Mach ring!)
            if (t < 42.0F) {
                float sp = t / 42.0F;
                float shockR = 8.0F + sp * 88.0F;
                for (int i = 0; i < 36; i++) {
                    float a = (float) i / 36.0F * TWO_PI;
                    float sz = 7.5F + sp * 10.0F;
                    addCloudPuff(ex + Mth.cos(a) * shockR, ey + 6.0F + sp * 14.0F, ez + Mth.sin(a) * shockR,
                            sz * 1.3F, sz * 0.75F, 0.0F,
                            0.95F, 0.92F, 0.88F, (1.0F - sp) * 0.42F, i & 3, false);
                }
            }
        }
    }

    // =========================================================================
    // 4. ERUPCAO VULCANICA PLINIANA — 100% VOLUMETRICA (CINZAS + MAGMA + GUARDA-CHUVA)
    // =========================================================================
    private static void queueVolcanoVolumes(DisasterEntity d, float ex, float ey, float ez, float time,
                                            float sunX, float sunY, float sunZ, float dayLight) {
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 30.0F, 85.0F);
        if (env <= 0.02F) return;

        int seed = d.getId() * 7919;
        float flash = d.getFlash();
        float plumeH = Math.min(118.0F, 22.0F + d.getAge() * 1.15F);

        // A) Fogo e magma jorrando na garganta da cratera (aditivo!)
        for (int i = 0; i < 42; i++) {
            float h1 = hash(seed + i * 19 + 5);
            float h2 = hash(seed + i * 37 + 17);
            float cyc = (h1 + time * 0.048F) % 1.0F;
            float ang = h2 * TWO_PI + time * 0.08F;
            float r = (1.0F + cyc * 5.5F) * h2;
            float ly = 3.0F + cyc * 24.0F;
            float size = (5.5F + cyc * 6.5F) * (1.0F - cyc * 0.35F);
            addFirePuff(ex + Mth.cos(ang) * r, ey + ly, ez + Mth.sin(ang) * r,
                    size, size * 1.15F, time * 0.15F + i,
                    1.0F, Mth.clamp(0.75F - cyc * 0.55F, 0.15F, 1.0F), 0.06F,
                    (1.0F - cyc) * 0.72F * env, i & 3, (i & 1) != 0);
        }

        // B) Coluna Pliniana gigante de cinzas subindo continuamente (135 pufes)
        for (int i = 0; i < 135; i++) {
            float h1 = hash(seed + i * 29 + 107);
            float h2 = hash(seed + i * 53 + 211);
            float h = (h1 + time * 0.0085F) % 1.0F;
            float ly = 4.0F + h * plumeH;
            float colR = 4.5F + h * 15.5F + (float) Math.pow(h, 3.0D) * 14.0F;
            float ang = h2 * TWO_PI + h * 4.0F - time * 0.025F;
            float rad = colR * (0.35F + 0.65F * Mth.sqrt(hash(seed + i * 73)));

            float lx = Mth.cos(ang) * rad;
            float lz = Mth.sin(ang) * rad;
            float size = (8.5F + h * 17.5F) * (0.80F + h2 * 0.40F);

            float sunSide = Mth.clamp((Mth.cos(ang) * sunX + Mth.sin(ang) * sunZ) * 0.30F + 0.62F, 0.32F, 1.05F);
            float magmaGlow = Mth.clamp(1.0F - h * 2.7F, 0.0F, 1.0F);
            float lGlow = flash * Mth.clamp(h * 1.3F, 0.0F, 1.0F);

            float baseAsh = (0.16F + h * 0.10F) * sunSide * dayLight;
            float cr = Mth.clamp(baseAsh + magmaGlow * 0.85F + lGlow * 0.72F, 0.0F, 1.0F);
            float cg = Mth.clamp(baseAsh * 0.94F + magmaGlow * 0.28F + lGlow * 0.70F, 0.0F, 1.0F);
            float cb = Mth.clamp(baseAsh * 0.92F + magmaGlow * 0.04F + lGlow * 0.92F, 0.0F, 1.0F);
            float a = Mth.clamp(0.84F * env, 0.0F, 0.90F);

            addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.12F, size * 0.95F,
                    (h2 - 0.5F) * 0.75F, cr, cg, cb, a, i & 3, (i & 2) != 0);
        }

        // C) Nuvem Guarda-Chuva de cinzas na estratosfera (85 pufes)
        if (plumeH > 62.0F) {
            float capEnv = Mth.clamp((plumeH - 62.0F) / 45.0F, 0.0F, 1.0F) * env;
            for (int i = 0; i < 85; i++) {
                float h1 = hash(seed + i * 43 + 503);
                float h2 = hash(seed + i * 67 + 601);
                float rNorm = Mth.sqrt(h1);
                float rad = 10.0F + rNorm * 68.0F * capEnv;
                float ang = h2 * TWO_PI + time * 0.004F;
                float ly = plumeH - 6.0F + (hash(seed + i * 89) - 0.3F) * 18.0F;
                float size = 18.0F + h1 * 18.0F;
                float lGlow = flash * Mth.clamp(1.0F - rNorm * 1.2F, 0.0F, 1.0F);
                float ashL = (0.18F + (1.0F - rNorm) * 0.08F) * dayLight;
                addCloudPuff(ex + Mth.cos(ang) * rad, ey + ly, ez + Mth.sin(ang) * rad,
                        size * 1.30F, size * 0.82F, (h2 - 0.5F) * 0.45F,
                        Mth.clamp(ashL + lGlow * 0.70F, 0.0F, 1.0F),
                        Mth.clamp(ashL * 0.94F + lGlow * 0.68F, 0.0F, 1.0F),
                        Mth.clamp(ashL * 0.94F + lGlow * 0.88F, 0.0F, 1.0F),
                        (1.05F - rNorm * 0.65F) * 0.76F * capEnv, i & 3, (i & 1) != 0);
            }
        }

        // D) Fluxo Piroclastico rasteiro (64 pufes de cinza quente correndo pelo chao!)
        float surgeR = Math.min(50.0F, 9.0F + d.getAge() * 0.14F);
        for (int i = 0; i < 64; i++) {
            float h1 = hash(seed + i * 31 + 911);
            float h2 = hash(seed + i * 71 + 997);
            float ang = (float) i / 64.0F * TWO_PI + (h1 - 0.5F) * 0.2F;
            float rad = surgeR * (0.65F + h2 * 0.35F);
            float size = 7.5F + h1 * 7.0F;
            float baseL = 0.24F * dayLight;
            addCloudPuff(ex + Mth.cos(ang) * rad, ey + 2.5F + h2 * 5.0F, ez + Mth.sin(ang) * rad,
                    size * 1.20F, size * 0.88F, time * 0.08F + i,
                    Mth.clamp(baseL + 0.12F, 0.0F, 1.0F),
                    Mth.clamp(baseL + 0.04F, 0.0F, 1.0F),
                    baseL, 0.66F * env, (i + 1) & 3, (i & 2) != 0);
        }
    }

    // =========================================================================
    // 5. TERREMOTO — POEIRA SISMICA VOLUMETRICA SUBINDO DAS FALHAS TECTONICAS
    // =========================================================================
    private static void queueEarthquakeVolumes(DisasterEntity d, float ex, float ey, float ez,
                                               float time, float dayLight) {
        if (d.getPhase() == 0) return;
        float env = DisasterEntity.computeLifeEnvelope(d.getAge(), d.getMaxAge(), 65.0F, 60.0F);
        if (env <= 0.02F) return;

        int seed = d.getId() * 3571;
        float maxDist = Math.min(44.0F, (d.getAge() - 55) * 0.34F);
        if (maxDist < 2.0F) return;

        for (int branch = 0; branch < 3; branch++) {
            double baseAngle = (d.getId() * 1.13D) + branch * (Math.PI * 2.0D / 3.0D);
            for (int i = 0; i < 30; i++) {
                float h1 = hash(seed + branch * 131 + i * 23);
                float h2 = hash(seed + branch * 211 + i * 47);
                float cyc = (h1 + time * 0.018F) % 1.0F;
                float dist = ((float) i / 29.0F) * maxDist;
                double zigzag = Math.sin(dist * 0.28D + branch * 2.1D) * 0.42D;
                float lx = (float) (Math.cos(baseAngle + zigzag) * dist) + (h2 - 0.5F) * 4.5F;
                float lz = (float) (Math.sin(baseAngle + zigzag) * dist) + (h1 - 0.5F) * 4.5F;
                float ly = 1.2F + cyc * 9.5F;
                float size = 4.5F + cyc * 6.5F;

                float a = Mth.sin(cyc * (float) Math.PI) * 0.48F * env;
                addCloudPuff(ex + lx, ey + ly, ez + lz, size * 1.25F, size * 0.90F,
                        (h2 - 0.5F) * 0.6F, 0.46F * dayLight, 0.40F * dayLight, 0.32F * dayLight,
                        a, (i + branch) & 3, (i & 1) != 0);
            }
        }
    }

    // =========================================================================
    // ENGINE DE BILLBOARDS VOLUMETRICOS (DEPTH-SORTED + UV ATLAS 2x2)
    // =========================================================================
    private static void addCloudPuff(float wx, float wy, float wz, float halfW, float halfH, float roll,
                                     float r, float g, float b, float a, int tile, boolean flipX) {
        if (a <= 0.015F || cloudCount >= MAX_CLOUD_PUFFS) return;
        Puff p = CLOUD_POOL[cloudCount++];
        p.wx = wx; p.wy = wy; p.wz = wz;
        p.halfW = halfW; p.halfH = halfH; p.roll = roll;
        p.r = r; p.g = g; p.b = b; p.a = a;
        p.tile = tile & 3; p.flipX = flipX;
        p.distSq = wx * wx + wy * wy + wz * wz;
    }

    private static void addFirePuff(float wx, float wy, float wz, float halfW, float halfH, float roll,
                                    float r, float g, float b, float a, int tile, boolean flipX) {
        if (a <= 0.015F || fireCount >= MAX_FIRE_PUFFS) return;
        Puff p = FIRE_POOL[fireCount++];
        p.wx = wx; p.wy = wy; p.wz = wz;
        p.halfW = halfW; p.halfH = halfH; p.roll = roll;
        p.r = r; p.g = g; p.b = b; p.a = a;
        p.tile = tile & 3; p.flipX = flipX;
        p.distSq = wx * wx + wy * wy + wz * wz;
    }

    private static void drawPuffBatch(Matrix4f mat, Puff[] pool, int count,
                                      float rightX, float rightY, float rightZ,
                                      float upX, float upY, float upZ) {
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder buf = tess.getBuilder();
        buf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);

        for (int i = 0; i < count; i++) {
            Puff p = pool[i];
            float cr = Mth.cos(p.roll);
            float sr = Mth.sin(p.roll);

            float ax = (rightX * cr + upX * sr) * p.halfW;
            float ay = (rightY * cr + upY * sr) * p.halfW;
            float az = (rightZ * cr + upZ * sr) * p.halfW;

            float bx = (-rightX * sr + upX * cr) * p.halfH;
            float by = (-rightY * sr + upY * cr) * p.halfH;
            float bz = (-rightZ * sr + upZ * cr) * p.halfH;

            // Atlas 2x2 com pequena margem interna (0.008) para evitar sangramento de borda com blur:true
            int col = p.tile & 1;
            int row = (p.tile >> 1) & 1;
            float u0 = col * 0.5F + 0.008F;
            float u1 = (col + 1) * 0.5F - 0.008F;
            float v0 = row * 0.5F + 0.008F;
            float v1 = (row + 1) * 0.5F - 0.008F;
            if (p.flipX) {
                float tmp = u0; u0 = u1; u1 = tmp;
            }

            float cx = p.wx, cy = p.wy, cz = p.wz;
            float r = p.r, g = p.g, b = p.b, a = p.a;

            buf.vertex(mat, cx - ax - bx, cy - ay - by, cz - az - bz).uv(u0, v1).color(r, g, b, a).endVertex();
            buf.vertex(mat, cx + ax - bx, cy + ay - by, cz + az - bz).uv(u1, v1).color(r, g, b, a).endVertex();
            buf.vertex(mat, cx + ax + bx, cy + ay + by, cz + az + bz).uv(u1, v0).color(r, g, b, a).endVertex();
            buf.vertex(mat, cx - ax + bx, cy - ay + by, cz - az + bz).uv(u0, v0).color(r, g, b, a).endVertex();
        }

        BufferUploader.drawWithShader(buf.end());
    }

    private static float hash(int n) {
        n = (n << 13) ^ n;
        int m = (n * (n * n * 15731 + 789221) + 1376312589) & 0x7fffffff;
        return m / 2147483647.0F;
    }

    private static class Puff {
        float wx, wy, wz;
        float halfW, halfH, roll;
        float r, g, b, a;
        int tile;
        boolean flipX;
        float distSq;
    }

    // =========================================================================
    // MALHA 3D PROCEDURAL DO ASTEROIDE (1.280 TRIANGULOS + CRATERAS + UV TRIPLANAR)
    // =========================================================================
    private static class AsteroidGeometry {
        final float[] px, py, pz;
        final float[] nx, ny, nz;
        final float[] uvU, uvV;
        final float[] crevice;
        final int vertexCount;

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
            this.uvU = new float[vertexCount];
            this.uvV = new float[vertexCount];
            this.crevice = new float[vertexCount];

            for (int i = 0; i < vertexCount; i++) {
                float[] dir = tris.get(i);
                float[] disp = sculptPoint(dir[0], dir[1], dir[2]);
                px[i] = disp[0];
                py[i] = disp[1];
                pz[i] = disp[2];
                crevice[i] = disp[3];
            }

            for (int i = 0; i < vertexCount; i += 3) {
                float ax = px[i + 1] - px[i], ay = py[i + 1] - py[i], az = pz[i + 1] - pz[i];
                float bx = px[i + 2] - px[i], by = py[i + 2] - py[i], bz = pz[i + 2] - pz[i];
                float cx = ay * bz - az * by;
                float cy = az * bx - ax * bz;
                float cz = ax * by - ay * bx;
                float len = Mth.sqrt(cx * cx + cy * cy + cz * cz);
                if (len < 1e-6F) len = 1.0F;
                cx /= len; cy /= len; cz /= len;
                if (cx * px[i] + cy * py[i] + cz * pz[i] < 0.0F) {
                    cx = -cx; cy = -cy; cz = -cz;
                }

                // UV triplanar por triangulo -> textura basaltica nitida sem costura nos polos!
                float anx = Math.abs(cx), any = Math.abs(cy), anz = Math.abs(cz);
                for (int k = 0; k < 3; k++) {
                    int idx = i + k;
                    nx[idx] = cx;
                    ny[idx] = cy;
                    nz[idx] = cz;
                    if (any >= anx && any >= anz) {
                        uvU[idx] = px[idx] * 0.85F;
                        uvV[idx] = pz[idx] * 0.85F;
                    } else if (anx >= any && anx >= anz) {
                        uvU[idx] = pz[idx] * 0.85F;
                        uvV[idx] = py[idx] * 0.85F;
                    } else {
                        uvU[idx] = px[idx] * 0.85F;
                        uvV[idx] = py[idx] * 0.85F;
                    }
                }
            }
        }

        private static void subdivide(float[] a, float[] b, float[] c, int depth, List<float[]> out) {
            if (depth == 0) {
                out.add(a); out.add(b); out.add(c);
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
            float n1 = Mth.sin(dx * 3.2F + dy * 2.1F) * Mth.cos(dz * 3.4F - dx * 1.5F);
            float n2 = Mth.sin(dy * 6.5F - dz * 5.2F + 1.2F) * Mth.cos(dx * 6.1F + dy * 4.3F);
            float n3 = Mth.sin(dz * 11.4F + dx * 9.8F) * Mth.cos(dy * 10.7F - dz * 8.2F);
            float ridge = 1.0F - Math.abs(Mth.sin(dx * 5.1F + dy * 4.7F - dz * 5.6F));
            float r = 1.0F + n1 * 0.14F + n2 * 0.065F + n3 * 0.03F + (ridge - 0.5F) * 0.05F;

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
                        float rim = 1.0F - (q - 1.0F) / 0.28F;
                        r += rim * rim * cr[4] * 0.34F;
                    }
                }
            }
            return new float[]{dx * r * 1.18F, dy * r * 0.86F, dz * r * 1.06F, creviceMask};
        }

        private static float[] norm(float x, float y, float z) {
            float l = Mth.sqrt(x * x + y * y + z * z);
            return new float[]{x / l, y / l, z / l};
        }
    }
                                            }
