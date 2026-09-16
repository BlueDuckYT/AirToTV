package com.fishsim.core;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;

import java.util.HashMap;
import java.util.Map;

/**
 * Builds and caches procedural fish sprites, one small multi-frame animation strip per distinct
 * combination of *shape*-relevant genes (SPEC.md §7.1: "draw fish procedurally from their genes
 * ... cache generated fish textures per genome where practical"). Genes are quantized into a
 * handful of buckets each, so the cache stays bounded (a few hundred textures at most) instead of
 * growing with population size or genetic diversity — many fish share a bucket and reuse the same
 * texture.
 *
 * Deliberately excludes {@code bodyLength} and {@code bodyHue} from the cache key: body size is
 * applied as a uniform draw-time scale (same approach the old triangle renderer used) and color
 * as a draw-time tint (see {@link FishRenderer}), so the *same* cached grayscale shape works at
 * any size and under any of the three color overlay modes (SPEC.md §7.2) without multiplying the
 * cache by hue or by color mode. Only genes that change the actual silhouette — mouth notch size,
 * spine count, armor plating lines, a toxicity warning-band pattern — and metabolismRate (tail fin
 * size, a creative stand-in for SPEC.md §5.3's undefined "tail and fin sizes" gene) affect the key.
 */
final class FishSpriteCache {

    static final int FRAME_COUNT = 4;
    private static final int FRAME_WIDTH = 64;
    private static final int FRAME_HEIGHT = 32;

    /** Fish-local geometry: nose at +X, occupying most of the frame; origin near the frame center. */
    private static final float CX = FRAME_WIDTH * 0.5f;
    private static final float CY = FRAME_HEIGHT * 0.5f;

    private final Map<Integer, TextureRegion[]> cache = new HashMap<>();
    private final java.util.List<Texture> ownedTextures = new java.util.ArrayList<>();

    TextureRegion[] framesFor(Genome genome) {
        int mouthBucket = bucketOf(genome.get(GeneRegistry.MOUTH_SIZE_INDEX),
            GeneRegistry.STANDARD.get(GeneRegistry.MOUTH_SIZE_INDEX).min, GeneRegistry.STANDARD.get(GeneRegistry.MOUTH_SIZE_INDEX).max, 4);
        int armorBucket = bucketOf(genome.get(GeneRegistry.ARMOR_INDEX), 0f, 1f, 3);
        int spinesBucket = bucketOf(genome.get(GeneRegistry.SPINES_INDEX), 0f, 1f, 4);
        boolean toxic = genome.get(GeneRegistry.TOXICITY_INDEX) > 0.3f;
        int tailBucket = bucketOf(genome.get(GeneRegistry.METABOLISM_RATE_INDEX),
            GeneRegistry.STANDARD.get(GeneRegistry.METABOLISM_RATE_INDEX).min, GeneRegistry.STANDARD.get(GeneRegistry.METABOLISM_RATE_INDEX).max, 3);

        int key = ((((mouthBucket * 3 + armorBucket) * 4 + spinesBucket) * 2 + (toxic ? 1 : 0)) * 3 + tailBucket);
        return cache.computeIfAbsent(key,
            k -> buildFrames(mouthBucket, armorBucket, spinesBucket, toxic, tailBucket));
    }

    private static int bucketOf(float value, float min, float max, int bucketCount) {
        float fraction = (value - min) / (max - min);
        int bucket = (int) (fraction * bucketCount);
        return Math.max(0, Math.min(bucketCount - 1, bucket));
    }

    private TextureRegion[] buildFrames(int mouthBucket, int armorBucket, int spinesBucket, boolean toxic, int tailBucket) {
        Pixmap sheet = new Pixmap(FRAME_WIDTH * FRAME_COUNT, FRAME_HEIGHT, Pixmap.Format.RGBA8888);
        for (int frame = 0; frame < FRAME_COUNT; frame++) {
            float tailSwing = (float) Math.sin(frame * (Math.PI * 2 / FRAME_COUNT)) * 8f;
            drawFishFrame(sheet, frame * FRAME_WIDTH, mouthBucket, armorBucket, spinesBucket, toxic, tailBucket, tailSwing);
        }
        Texture texture = new Texture(sheet);
        sheet.dispose();
        ownedTextures.add(texture);

        TextureRegion[] frames = new TextureRegion[FRAME_COUNT];
        for (int i = 0; i < FRAME_COUNT; i++) {
            frames[i] = new TextureRegion(texture, i * FRAME_WIDTH, 0, FRAME_WIDTH, FRAME_HEIGHT);
        }
        return frames;
    }

    private void drawFishFrame(Pixmap sheet, int ox, int mouthBucket, int armorBucket, int spinesBucket,
                                boolean toxic, int tailBucket, float tailSwing) {
        sheet.setBlending(Pixmap.Blending.None);
        Color body = new Color(1f, 1f, 1f, 1f);
        sheet.setColor(body);

        // Body: a convex hexagon (nose - shoulders - waist - tail base), filled as a triangle fan
        // from its centroid. Faces +X; a fixed silhouette scaled uniformly at draw time by the
        // bodyLength gene (see FishRenderer), so this shape doesn't need its own bodyLength axis.
        float[] px = {ox + CX + 22, ox + CX + 8, ox + CX - 12, ox + CX - 21, ox + CX - 21, ox + CX - 12, ox + CX + 8};
        float[] py = {CY, CY - 9, CY - 6, CY - 3, CY + 3, CY + 6, CY + 9};
        float centroidX = ox + CX - 2;
        for (int i = 0; i < px.length; i++) {
            int next = (i + 1) % px.length;
            sheet.fillTriangle((int) centroidX, (int) CY, (int) px[i], (int) py[i], (int) px[next], (int) py[next]);
        }

        // Tail fin: attached at the tail-base edge, swinging with the animation phase.
        float tailBaseX = ox + CX - 21;
        float tailLength = 10f + tailBucket * 6f; // metabolismRate -> a bigger, more powerful-looking tail
        sheet.fillTriangle((int) tailBaseX, (int) (CY - 3), (int) tailBaseX, (int) (CY + 3),
            (int) (tailBaseX - tailLength), (int) (CY + tailSwing));

        // Mouth notch: erase a wedge at the nose, sized by mouthSize (SPEC.md §7.1 "mouth").
        sheet.setColor(0f, 0f, 0f, 0f);
        float noseX = ox + CX + 22;
        float notch = 3f + mouthBucket * 2.5f;
        sheet.fillTriangle((int) noseX, (int) CY, (int) (noseX - notch), (int) (CY - notch * 0.5f), (int) (noseX - notch), (int) (CY + notch * 0.5f));

        // Eye: a fixed small dot near the nose (SPEC.md §7.1 "eye size" has no dedicated gene yet — see docs/DECISIONS.md).
        sheet.setColor(0f, 0f, 0f, 1f);
        sheet.fillCircle((int) (ox + CX + 12), (int) (CY - 2), 2);

        // Spines: SPEC.md §7.1/§4.8 - dorsal spikes, count from the spines gene.
        sheet.setColor(0.85f, 0.85f, 0.85f, 1f);
        for (int s = 0; s < spinesBucket; s++) {
            float sx = ox + CX + 4 - s * 7f;
            sheet.fillTriangle((int) (sx - 2), (int) (CY - 7), (int) (sx + 2), (int) (CY - 7), (int) sx, (int) (CY - 13));
        }

        // Armor: faint scale-plating lines, more of them at higher armor.
        if (armorBucket > 0) {
            sheet.setColor(0.9f, 0.9f, 0.9f, 0.9f);
            int lines = armorBucket * 2;
            for (int l = 0; l < lines; l++) {
                float lx = ox + CX + 14 - l * (26f / Math.max(1, lines));
                sheet.drawLine((int) lx, (int) (CY - 7), (int) (lx - 4), (int) (CY + 7));
            }
        }

        // Toxicity: erase diagonal bands across the body as a warning pattern (SPEC.md §4.8
        // aposematism) - a shape-level signal rather than a second tint color, so it still works
        // whichever color overlay mode (SPEC.md §7.2) is currently tinting this sprite.
        if (toxic) {
            sheet.setColor(0f, 0f, 0f, 0f);
            for (int b = 0; b < 3; b++) {
                float bx = ox + CX + 15 - b * 13f;
                sheet.fillTriangle((int) bx, (int) (CY - 9), (int) (bx + 3), (int) (CY - 9), (int) (bx - 3), (int) (CY + 9));
            }
        }
        sheet.setBlending(Pixmap.Blending.SourceOver);
    }

    void dispose() {
        for (Texture texture : ownedTextures) {
            texture.dispose();
        }
        ownedTextures.clear();
        cache.clear();
    }
}
