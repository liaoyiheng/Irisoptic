package app.irisoptic.corebridge

import android.os.Build
import android.os.Process
import android.util.Log

sealed interface IrisBridgeLoadResult {
    val processAbis: List<String>

    data class Loaded(override val processAbis: List<String>) : IrisBridgeLoadResult
    data class Failed(override val processAbis: List<String>, val error: Throwable) : IrisBridgeLoadResult
}

/** Checks whether the process can link iris_ffi before the generated bindings validate the UniFFI contract. */
object IrisBridgeLoader {
    private const val LIBRARY_NAME = "iris_ffi"
    private const val TAG = "IrisBridgeLoader"
    private var loaded: IrisBridgeLoadResult.Loaded? = null

    @Synchronized
    fun load(): IrisBridgeLoadResult {
        loaded?.let { return it }
        val processAbis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        val abis = processAbis.toList()
        try {
            System.loadLibrary(LIBRARY_NAME)
        } catch (error: UnsatisfiedLinkError) {
            return reportFailure(abis, error)
        } catch (error: SecurityException) {
            return reportFailure(abis, error)
        }

        Log.i(TAG, "Loaded $LIBRARY_NAME (process ABIs: $abis)")
        return IrisBridgeLoadResult.Loaded(abis).also { loaded = it }
    }

    private fun reportFailure(abis: List<String>, error: Throwable): IrisBridgeLoadResult.Failed {
        Log.e(TAG, "Could not load $LIBRARY_NAME (process ABIs: $abis)", error)
        return IrisBridgeLoadResult.Failed(abis, error)
    }
}
