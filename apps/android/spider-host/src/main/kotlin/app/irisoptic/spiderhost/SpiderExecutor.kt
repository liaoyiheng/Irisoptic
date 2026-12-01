package app.irisoptic.spiderhost

import com.github.catvod.crawler.Spider
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Isolated executor for CatVod [Spider] invocations with strict timeout and Throwable containment.
 */
class SpiderExecutor(
    private val executor: ExecutorService = defaultExecutor(),
) {
    fun execute(spider: Spider, request: SpiderCallRequest): SpiderCallResult {
        if (request.timeoutMs <= 0L) {
            return SpiderCallResult.failure("Invalid timeoutMs: ${request.timeoutMs}")
        }
        val future = try {
            executor.submit(Callable<String> { dispatch(spider, request) })
        } catch (t: Throwable) {
            return SpiderCallResult.failure("Failed to submit spider call: ${t.describe()}")
        }

        return try {
            val payload = future.get(request.timeoutMs, TimeUnit.MILLISECONDS)
            SpiderCallResult.success(payload)
        } catch (_: TimeoutException) {
            future.cancel(true)
            SpiderCallResult.failure(
                "Spider action '${request.action.wireName}' timed out after ${request.timeoutMs}ms"
            )
        } catch (e: ExecutionException) {
            val root = e.cause ?: e
            SpiderCallResult.failure(
                "Spider action '${request.action.wireName}' failed: ${root.describe()}"
            )
        } catch (e: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            SpiderCallResult.failure(
                "Spider action '${request.action.wireName}' interrupted: ${e.describe()}"
            )
        } catch (t: Throwable) {
            future.cancel(true)
            SpiderCallResult.failure(
                "Spider action '${request.action.wireName}' error: ${t.describe()}"
            )
        }
    }

    fun executeAction(
        spider: Spider,
        action: String,
        timeoutMs: Long = SpiderCallRequest.DEFAULT_TIMEOUT_MS,
        filter: Boolean = false,
        typeId: String = "",
        page: String = "1",
        extend: Map<String, String> = emptyMap(),
        keyword: String = "",
        quick: Boolean = false,
        ids: List<String> = emptyList(),
        flag: String = "",
        playId: String = "",
        vipFlags: List<String> = emptyList(),
    ): SpiderCallResult {
        val parsed = SpiderAction.fromWireName(action)
            ?: return SpiderCallResult.failure("Unsupported spider action: '$action'")
        return execute(
            spider = spider,
            request = SpiderCallRequest(
                action = parsed,
                filter = filter,
                typeId = typeId,
                page = page,
                extend = extend,
                keyword = keyword,
                quick = quick,
                ids = ids,
                flag = flag,
                playId = playId,
                vipFlags = vipFlags,
                timeoutMs = timeoutMs,
            ),
        )
    }

    fun shutdown() {
        executor.shutdownNow()
    }

    private fun dispatch(spider: Spider, request: SpiderCallRequest): String {
        val result: String? = when (request.action) {
            SpiderAction.HOME -> spider.homeContent(request.filter)
            SpiderAction.LIST -> spider.categoryContent(
                request.typeId,
                request.page,
                request.filter,
                HashMap(request.extend),
            )
            SpiderAction.SEARCH -> {
                if (request.page.isBlank()) {
                    spider.searchContent(request.keyword, request.quick)
                } else {
                    spider.searchContent(request.keyword, request.quick, request.page)
                }
            }
            SpiderAction.DETAIL -> spider.detailContent(ArrayList(request.ids))
            SpiderAction.PLAY -> spider.playerContent(
                request.flag,
                request.playId,
                ArrayList(request.vipFlags),
            )
        }
        return result.orEmpty()
    }

    private fun Throwable.describe(): String {
        val name = this::class.java.simpleName.ifBlank { this::class.java.name }
        val msg = message?.takeIf { it.isNotBlank() }
        return if (msg != null) "$name: $msg" else name
    }

    companion object {
        private fun defaultExecutor(): ExecutorService {
            val counter = AtomicInteger(1)
            return Executors.newCachedThreadPool(
                ThreadFactory { runnable ->
                    Thread(runnable, "iris-spider-exec-${counter.getAndIncrement()}").apply {
                        isDaemon = true
                    }
                }
            )
        }
    }
}
