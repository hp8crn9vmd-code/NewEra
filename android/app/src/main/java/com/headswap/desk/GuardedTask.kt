package com.headswap.desk

/**
 * A task for a scheduled executor. The executor drops a repeated task for good, and without a word, once it throws: the
 * arrows of the cluster would stop until the next drive. Here the fault goes to the log and the next round comes as
 * planned. A fault that repeats every round is written once, until the task has succeeded again.
 */
internal class GuardedTask(private val name: String, private val report: (String, Exception) -> Unit = AppLog::e,
                           private val task: () -> Unit) : Runnable {
    private var lastFault: String? = null

    override fun run() {
        try {
            task()
            lastFault = null
        } catch (e: Exception) {
            val fault = "${e.javaClass.name}: ${e.message}"
            if (fault != lastFault) report(name, e)
            lastFault = fault
        }
    }
}
