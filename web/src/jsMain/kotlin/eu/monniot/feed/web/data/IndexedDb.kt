@file:Suppress("NOTHING_TO_INLINE")

package eu.monniot.feed.web.data

import org.w3c.dom.events.Event
import org.w3c.dom.events.EventTarget

/**
 * Minimal Kotlin/JS external declarations for the IndexedDB API.
 *
 * Only the subset needed by [IndexedDbArticleStore] is declared here.
 * The browser stdlib (`org.w3c.dom`) does not include IndexedDB types,
 * so we provide typed wrappers over the raw JS objects.
 */

external class IDBFactory {
    fun open(name: String, version: Int): IDBOpenDBRequest
    fun deleteDatabase(name: String): IDBOpenDBRequest
}

external class IDBOpenDBRequest : EventTarget {
    var result: dynamic
    var error: dynamic
    var onupgradeneeded: ((Event) -> Unit)?
    var onsuccess: ((Event) -> Unit)?
    var onerror: ((Event) -> Unit)?
}

external class IDBDatabase : EventTarget {
    val objectStoreNames: dynamic
    fun transaction(storeNames: Array<String>, mode: String): IDBTransaction
    fun createObjectStore(name: String, options: dynamic = definedExternally): IDBObjectStore
    fun close()
    var onversionchange: ((Event) -> Unit)?
    var onclose: ((Event) -> Unit)?
}

external class IDBTransaction : EventTarget {
    fun objectStore(name: String): IDBObjectStore
    var oncomplete: ((Event) -> Unit)?
    var onerror: ((Event) -> Unit)?
    var onabort: ((Event) -> Unit)?
    var error: dynamic
}

external class IDBObjectStore : EventTarget {
    val indexNames: dynamic
    fun put(value: dynamic): IDBRequest
    fun get(key: dynamic): IDBRequest
    fun delete(key: dynamic): IDBRequest
    fun clear(): IDBRequest
    fun count(query: dynamic = definedExternally): IDBRequest
    fun openCursor(range: dynamic = definedExternally, direction: String = definedExternally): IDBRequest
    fun createIndex(name: String, keyPath: dynamic, options: dynamic = definedExternally): dynamic
    fun index(name: String): IDBIndex
}

external class IDBIndex {
    fun getAllKeys(query: dynamic = definedExternally): IDBRequest
    fun openCursor(range: dynamic = definedExternally, direction: String = definedExternally): IDBRequest
    fun count(query: dynamic = definedExternally): IDBRequest
}

external class IDBRequest : EventTarget {
    var result: dynamic
    var error: dynamic
    var onsuccess: ((Event) -> Unit)?
    var onerror: ((Event) -> Unit)?
}

external class IDBCursor {
    val key: dynamic
    val value: dynamic
    fun `continue`()
}

external class IDBKeyRange {
    companion object {
        fun bound(lower: dynamic, upper: dynamic, lowerOpen: Boolean = definedExternally, upperOpen: Boolean = definedExternally): IDBKeyRange
        fun only(value: dynamic): IDBKeyRange
        fun lowerBound(lower: dynamic, open: Boolean = definedExternally): IDBKeyRange
        fun upperBound(upper: dynamic, open: Boolean = definedExternally): IDBKeyRange
    }
}

/** Access `window.indexedDB` (or its prefixed variants). */
inline fun getIndexedDB(): IDBFactory =
    js("(window.indexedDB || window.mozIndexedDB || window.webkitIndexedDB || window.msIndexedDB)")
        .unsafeCast<IDBFactory>()

/**
 * Idempotently ensures every object store the app's single shared IndexedDB database
 * (`feed_articles`) needs exists. [IndexedDbArticleStore] and [IndexedDbFeedStore] both
 * open this same physical database at the same name/version, and IndexedDB fires
 * `onupgradeneeded` only on whichever [IDBFactory.open] call is first to observe an
 * out-of-date version — so the full schema has to be creatable from either store's
 * `open()`, not just one of them. Centralizing it here is what makes that true regardless
 * of call order.
 *
 * [upgrade] is the `versionchange` transaction of the open request, needed to change
 * indexes on a store that already exists.
 *
 * Every creation is guarded by [containsStore], so running this against an
 * already-up-to-date database (the common case: in production `IndexedDbArticleStore`
 * always opens first, so `IndexedDbFeedStore`'s own `onupgradeneeded` typically never even
 * fires) is a no-op that never touches, let alone drops, existing data.
 */
internal fun ensureFeedDbSchema(db: IDBDatabase, upgrade: IDBTransaction) {
    if (!containsStore(db.objectStoreNames, IndexedDbArticleStore.STORE_ARTICLES)) {
        val store = db.createObjectStore(IndexedDbArticleStore.STORE_ARTICLES, js("({keyPath: 'id'})"))
        store.createIndex(IndexedDbArticleStore.INDEX_FEED_ID, "feed_id")
    }
    ensureArticleIndexes(upgrade.objectStore(IndexedDbArticleStore.STORE_ARTICLES))
    if (!containsStore(db.objectStoreNames, IndexedDbArticleStore.STORE_META)) {
        db.createObjectStore(IndexedDbArticleStore.STORE_META, js("({keyPath: 'key'})"))
    }
    if (!containsStore(db.objectStoreNames, IndexedDbArticleStore.STORE_PENDING_MUTATIONS)) {
        db.createObjectStore(IndexedDbArticleStore.STORE_PENDING_MUTATIONS, js("({keyPath: 'id'})"))
    }
    // BUG-63 part 1: persists the FeedMeta display subset so ArticleItem.feedTitle
    // resolves offline. See IndexedDbFeedStore.
    if (!containsStore(db.objectStoreNames, IndexedDbFeedStore.STORE_FEEDS)) {
        db.createObjectStore(IndexedDbFeedStore.STORE_FEEDS, js("({keyPath: 'id'})"))
    }
    // BUG-63 part 2: persists the category list so the offline sidebar/subscriptions
    // screen can group feeds into folders. See IndexedDbCategoryStore.
    if (!containsStore(db.objectStoreNames, IndexedDbCategoryStore.STORE_CATEGORIES)) {
        db.createObjectStore(IndexedDbCategoryStore.STORE_CATEGORIES, js("({keyPath: 'id'})"))
    }
}

/**
 * Create the derived-key indexes (version 5) and backfill their keys onto records
 * written by earlier versions. Rewriting in place keeps the offline mirror and the
 * sync cursor intact, so upgrading doesn't force a re-download.
 */
private fun ensureArticleIndexes(store: IDBObjectStore) {
    val existing = store.asDynamic().indexNames
    if (containsStore(existing, IndexedDbArticleStore.INDEX_SORT)) return

    if (containsStore(existing, "by_published_seq")) store.asDynamic().deleteIndex("by_published_seq")
    store.createIndex(IndexedDbArticleStore.INDEX_SORT, arrayOf("sort_published", "seq"))
    store.createIndex(IndexedDbArticleStore.INDEX_FEED_SORT, arrayOf("feed_id", "sort_published", "seq"))
    store.createIndex(IndexedDbArticleStore.INDEX_UNREAD_SORT, arrayOf("unread", "sort_published", "seq"))
    store.createIndex(IndexedDbArticleStore.INDEX_FEED_UNREAD, arrayOf("feed_id", "unread"))

    // An exception here aborts the versionchange transaction, so the open fails and
    // every later load retries the same upgrade: the database would never open
    // again. A bad record is therefore repaired or skipped, never thrown on.
    val request = store.openCursor()
    request.onsuccess = {
        val cursor = request.result
        if (cursor != null) {
            val record = cursor.value
            try {
                // A record without a boolean is_read is treated as unread, and the
                // field is rewritten so later reads of the record don't throw either.
                if (jsTypeOf(record.is_read) != "boolean") record.is_read = false
                setIndexKeys(record)
                cursor.update(record)
            } catch (e: Throwable) {
                console.warn("v5 index backfill skipped article ${cursor.primaryKey}:", e)
            }
            cursor.`continue`()
        }
    }
    request.onerror = {
        console.error("v5 index backfill failed:", request.error)
    }
}

/** Check whether a DOMStringList contains a given name. */
internal fun containsStore(list: dynamic, name: String): Boolean =
    (list.contains(name) as Boolean?) ?: false
