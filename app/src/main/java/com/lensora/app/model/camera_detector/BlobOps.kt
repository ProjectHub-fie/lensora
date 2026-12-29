package com.lensora.app.model.camera_detector

/** Statistics computed for a single connected component. */
data class Blob(
    val area: Int,
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int,
    val sumIntensity: Long,
    val maxIntensity: Int
) {
    val width: Int get() = maxX - minX + 1
    val height: Int get() = maxY - minY + 1
    val cx: Float get() = (minX + maxX) / 2f
    val cy: Float get() = (minY + maxY) / 2f
    val meanIntensity: Float get() = if (area == 0) 0f else sumIntensity.toFloat() / area
}

/**
 * Linear-time connected-component labelling (4-connectivity) using a
 * disjoint-set structure with path compression.
 *
 * @param mask foreground mask where non-zero means foreground.
 * @param intensity optional per-pixel intensity (grayscale) used for statistics; may be null.
 */
object BlobOps {
    fun label(mask: ByteArray, intensity: ByteArray?, width: Int, height: Int): List<Blob> {
        val size = width * height
        if (size == 0) return emptyList()
        // Disjoint-set parent indexed by *label ids* (0..nextLabel-1).
        val labels = IntArray(size)
        val parent = IntArray(size)
        val rank = IntArray(size)
        var nextLabel = 0

        fun find(x: Int): Int {
            var r = x
            while (parent[r] != r) r = parent[r]
            var c = x
            while (c != r) { val p = parent[c]; parent[c] = r; c = p }
            return r
        }

        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra == rb) return
            if (rank[ra] < rank[rb]) parent[ra] = rb else {
                parent[rb] = ra
                if (rank[ra] == rank[rb]) rank[ra]++
            }
        }

        // Raster pass: provisional labels + union of label ids.
        for (i in 0 until size) {
            if (mask[i].toInt() == 0) continue
            val x = i % width
            val leftLabel = if (x > 0 && mask[i - 1].toInt() != 0) labels[i - 1] else -1
            val topLabel = if (i - width >= 0 && mask[i - width].toInt() != 0) labels[i - width] else -1
            when {
                leftLabel == -1 && topLabel == -1 -> {
                    labels[i] = nextLabel
                    parent[nextLabel] = nextLabel
                    nextLabel++
                }
                leftLabel != -1 && topLabel == -1 -> labels[i] = leftLabel
                leftLabel == -1 && topLabel != -1 -> labels[i] = topLabel
                else -> {
                    labels[i] = leftLabel
                    union(leftLabel, topLabel)
                }
            }
        }
        if (nextLabel == 0) return emptyList()

        // Normalise foreground labels to their component roots.
        for (i in 0 until size) {
            if (mask[i].toInt() != 0) labels[i] = find(labels[i])
        }

        val areas = IntArray(nextLabel)
        val minX = IntArray(nextLabel) { Int.MAX_VALUE }
        val minY = IntArray(nextLabel) { Int.MAX_VALUE }
        val maxX = IntArray(nextLabel) { -1 }
        val maxY = IntArray(nextLabel) { -1 }
        val sums = LongArray(nextLabel)
        val maxI = IntArray(nextLabel)

        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                val idx = row + x
                if (mask[idx].toInt() == 0) continue
                val l = labels[idx]
                areas[l]++
                if (x < minX[l]) minX[l] = x
                if (x > maxX[l]) maxX[l] = x
                if (y < minY[l]) minY[l] = y
                if (y > maxY[l]) maxY[l] = y
                val v = intensity?.get(idx)?.toInt()?.and(0xFF) ?: 0
                sums[l] += v
                if (v > maxI[l]) maxI[l] = v
            }
        }

        val blobs = ArrayList<Blob>()
        for (l in 0 until nextLabel) {
            if (areas[l] == 0) continue
            blobs.add(
                Blob(
                    area = areas[l],
                    minX = minX[l],
                    minY = minY[l],
                    maxX = maxX[l],
                    maxY = maxY[l],
                    sumIntensity = sums[l],
                    maxIntensity = maxI[l]
                )
            )
        }
        return blobs
    }

    /** Perimeter estimate: foreground pixels with at least one 4-neighbour background. */
    fun perimeterEstimate(mask: ByteArray, width: Int, height: Int, blob: Blob): Int {
        var perim = 0
        for (y in blob.minY..blob.maxY) {
            for (x in blob.minX..blob.maxX) {
                val idx = y * width + x
                if (mask[idx].toInt() == 1) {
                    val left = if (x > 0) mask[idx - 1].toInt() else 0
                    val right = if (x < width - 1) mask[idx + 1].toInt() else 0
                    val top = if (y > 0) mask[idx - width].toInt() else 0
                    val bottom = if (y < height - 1) mask[idx + width].toInt() else 0
                    if (left == 0 || right == 0 || top == 0 || bottom == 0) perim++
                }
            }
        }
        return perim
    }
}
