package com.morogoyo.ideavault.core.capture

import com.morogoyo.ideavault.core.storage.BlobStore
import com.morogoyo.ideavault.core.storage.DraftRepository
import com.morogoyo.ideavault.core.storage.IdeaRepository

/**
 * True discard path for Stylus Discard and Voice Cancel.
 * Clears persisted draft state and never creates an idea.
 */
object CaptureDiscard {
    fun discardDraft(
        drafts: DraftRepository,
        ideas: IdeaRepository,
        draftId: String,
        blobs: BlobStore? = null,
    ): Int {
        val draft = drafts.getDraft(draftId)
        draft?.audioBlob?.let { blobs?.delete(it) }
        drafts.deleteDraft(draftId)
        return ideas.listRecent(Int.MAX_VALUE).size
    }
}
