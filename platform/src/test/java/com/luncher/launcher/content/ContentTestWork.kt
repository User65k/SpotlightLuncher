package com.luncher.launcher.content

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Port reads run in Jobs in production, never on Robolectric's main test thread. */
internal fun <T> contentJob(work: () -> T): T {
    val executor = Executors.newSingleThreadExecutor()
    return try {
        executor.submit<T> { work() }.get(3, TimeUnit.SECONDS)
    } finally {
        executor.shutdownNow()
    }
}
