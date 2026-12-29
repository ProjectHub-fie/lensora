package com.lensora.app.data.camera

import androidx.camera.core.ImageProxy

/**
 * Single-consumer camera frame bus. One module at a time observes frames; the
 * current consumer receives and owns closing each ImageProxy.
 */
class CameraFrameBus {
    @Volatile
    var consumer: ((ImageProxy) -> Unit)? = null

    /** True while the front camera is active (preview is mirrored by CameraX). */
    @Volatile
    var mirrorFrames: Boolean = false

    fun publish(image: ImageProxy) {
        val current = consumer
        if (current != null) {
            try {
                current(image)
            } finally {
                image.close()
            }
        } else {
            image.close()
        }
    }
}
