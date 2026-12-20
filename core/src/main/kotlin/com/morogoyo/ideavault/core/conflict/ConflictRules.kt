package com.morogoyo.ideavault.core.conflict

import com.morogoyo.ideavault.core.DeviceId
import com.morogoyo.ideavault.core.Idea

/**
 * Clock-independent winner selection: higher revision wins; ties break by device ID.
 */
object ConflictRules {
    fun winner(left: Idea, right: Idea): Idea {
        require(left.id == right.id) { "conflict comparison requires the same idea id" }
        return when {
            left.revision > right.revision -> left
            right.revision > left.revision -> right
            left.deviceId.value <= right.deviceId.value -> left
            else -> right
        }
    }

    fun isConcurrent(leftParent: Long?, rightParent: Long?, leftRevision: Long, rightRevision: Long): Boolean =
        leftParent != null && leftParent == rightParent && leftRevision != rightRevision

    fun compareDeviceIds(left: DeviceId, right: DeviceId): Int = left.value.compareTo(right.value)
}
