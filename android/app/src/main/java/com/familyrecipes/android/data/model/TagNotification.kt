package com.familyrecipes.android.data.model

data class TagNotification(
    val id: Long,
    val tagId: Long,
    val actorName: String,
    val groupName: String,
    val tagText: String,
    val createdAt: String,
    val isRead: Boolean
)

data class TagNotificationPage(
    val items: List<TagNotification> = emptyList(),
    val unread: Int = 0
)
