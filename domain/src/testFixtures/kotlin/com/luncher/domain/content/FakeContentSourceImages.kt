package com.luncher.domain.content

/** Application images by publishing package, with each requested size kept for assertions. */
class FakeContentSourceImages<Image>(val images: MutableMap<String, Image> = mutableMapOf()) : ContentSourceImages<Image> {
    data class Request(val packageName: String, val size: Int)
    val requests = mutableListOf<Request>()

    override fun load(packageName: String, size: Int, stopped: () -> Boolean): Image? {
        requests += Request(packageName, size)
        return if (stopped()) null else images[packageName]
    }
}
