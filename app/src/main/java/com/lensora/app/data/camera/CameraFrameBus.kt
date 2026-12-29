package com.lensora.app.data.camera

import androidx.camera.core.ImageProxy

/**
 * Single-consumer camera frame bus. One module at a time observes frames;
 * the current consumer receives and owns closing each ImageProxy.
 */
class CameraFrameBus {
    @Volatile
    var consumer: ((ImageProxy) -> Unit)? = null

    fun publish(image: ImageProxy) {
        val c = consumer
        if (c != null) {
            try {
                c(image)
            } finally {
                image.close()
            }
        } else {
            image.close()
        }
    }
}
