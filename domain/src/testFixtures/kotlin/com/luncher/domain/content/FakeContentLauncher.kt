package com.luncher.domain.content

class FakeContentLauncher(var available: Boolean = true) : ContentLauncher {
    val opened = mutableListOf<ContentProgram>()
    override fun open(program: ContentProgram): Boolean {
        opened += program
        return available
    }
}
