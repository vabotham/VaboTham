package com.vabotham.shared.data

actual fun createWorkspaceCache(): WorkspaceCache = InMemoryWorkspaceCache()
