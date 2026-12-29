package com.kineticafeel.push

import java.io.File

internal fun bundledGlobalForTest(): PushGlobalPolicy {
    val file = listOf(File("src/main/assets/push/push_global.json"),
        File("push/src/main/assets/push/push_global.json")).first { it.isFile }
    return PushConfigParser.parseGlobal(file.readText())
}
