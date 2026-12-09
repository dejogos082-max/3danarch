package com.example.engine

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Shared deterministic Pacific Northwest TLOU Valley terrain math.
 * Used identically by:
 *   - Valley Terrain PBR Fragment Shader (dirt trail + mossy meadow splatting)
 *   - InteractiveGrassShader (keeping muddy trails clear & framing edges with lush grass)
 *   - BioRuinWorld (organic placement of ruins, pine groves, boulders, and fallen logs)
 *   - InteractiveTacticalMap (rendering topographic valley trails and terrain contours)
 */
object ValleyTerrainMath {

    /** X center of the main winding North-South muddy valley trail at world Z. */
    fun mainTrailX(z: Float): Float =
        sin(z * 0.068f) * 5.8f + cos(z * 0.031f) * 2.4f

    /** Z center of the secondary winding East-West woodland path at world X. */
    fun crossTrailZ(x: Float): Float =
        sin(x * 0.062f + 1.05f) * 5.2f - 1.8f

    /**
     * Returns a continuous [0..1] dirt-trail splat factor at world (x, z):
     *   0.0 = pure lush damp meadow grass
     *   1.0 = compacted muddy forest trail / camp clearing
     */
    fun trailMask(x: Float, z: Float): Float {
        val dMain = abs(x - mainTrailX(z))
        val dCross = abs(z - crossTrailZ(x))
        val edgeNoise = sin(x * 0.37f + z * 0.29f) * 0.42f + cos(x * 0.19f - z * 0.43f) * 0.28f

        val mainFactor = smoothstep(3.35f + edgeNoise, 1.35f + edgeNoise * 0.4f, dMain)
        val crossFactor = smoothstep(2.90f - edgeNoise * 0.8f, 1.15f, dCross)

        // Natural dirt clearing around the central forward bunker (-6, 6) & spawn (0, 0)
        val dCamp = hypot(x + 4.5f, z - 4.8f)
        val campFactor = smoothstep(6.2f + edgeNoise, 2.8f, dCamp) * 0.82f

        return max(max(mainFactor, crossFactor), campFactor).coerceIn(0f, 1f)
    }

    /** Matches the seamless 12m tileable micro-relief height of terrain_grass_tile.obj. */
    fun microReliefY(wx: Float, wz: Float): Float {
        val u = ((wx + 6f) / 12f)
        val v = ((wz + 6f) / 12f)
        val twoPi = 6.2831853f
        val h = sin(u * twoPi) * cos(v * twoPi) * 0.016f +
            sin((u * 2f + v) * twoPi) * 0.008f +
            cos((u - v * 2f) * twoPi) * 0.006f
        return h - 0.008f
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
