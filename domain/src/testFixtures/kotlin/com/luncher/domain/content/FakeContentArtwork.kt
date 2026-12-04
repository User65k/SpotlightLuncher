package com.luncher.domain.content

/** URI artwork in memory; absent entries leave the consumer's placeholder unchanged. */
class FakeContentArtwork<Image>(val images: MutableMap<String, Image> = mutableMapOf()) : ContentArtwork<Image> {
    data class Request(val uri: String, val width: Int, val height: Int)
    val requests = mutableListOf<Request>()

    override fun load(uri: String, width: Int, height: Int, stopped: () -> Boolean): Image? {
        requests += Request(uri, width, height)
        return if (stopped()) null else images[uri]
    }
}
