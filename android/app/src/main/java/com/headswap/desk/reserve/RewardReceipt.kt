package com.headswap.desk.reserve

/** Single-use callback admission. Completion is the only path to credit. */
internal class RewardReceipt {
    private var showing = false
    private var cancelled = false
    var attempted = false
        private set
    var credited = false
        private set

    fun beginShow(): Boolean {
        if (showing || cancelled) return false
        showing = true
        return true
    }

    fun complete(write: () -> Boolean): Boolean {
        if (!showing || cancelled || attempted) return false
        attempted = true
        credited = runCatching(write).getOrDefault(false)
        return credited
    }

    fun cancel() { cancelled = true }
}

/** Process-wide reservation prevents competing recharge or new projection attempts. */
internal object ReserveAdLease {
    private var owner: String? = null

    @Synchronized fun acquire(id: String): Boolean {
        if (owner != null) return false
        owner = id
        return true
    }

    @Synchronized fun release(id: String) {
        if (owner == id) owner = null
    }

    @Synchronized fun inUse(): Boolean = owner != null
}
