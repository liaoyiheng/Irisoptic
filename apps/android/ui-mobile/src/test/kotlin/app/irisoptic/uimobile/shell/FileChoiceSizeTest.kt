package app.irisoptic.uimobile.shell

import app.irisoptic.corebridge.obj

object FileChoiceSizeTest {
    @JvmStatic
    fun main(args: Array<String>) {
        check(formatFileChoiceSize(obj("sizeLabel" to "原始大小", "sizeText" to "替代大小", "sizeBytes" to 512)) == "原始大小")
        check(formatFileChoiceSize(obj("sizeLabel" to " ", "sizeText" to "640 MB", "sizeBytes" to 512)) == "640 MB")
        check(formatFileChoiceSize(obj("sizeBytes" to 51_754_355_917L)) == "48.2 GB")
        check(formatFileChoiceSize(obj("sizeBytes" to 1_986_422_374L, "size" to 512)) == "1.85 GB")
        check(formatFileChoiceSize(obj("sizeBytes" to (640L shl 20))) == "640 MB")
        check(formatFileChoiceSize(obj("sizeBytes" to 1536)) == "1.5 KB")
        check(formatFileChoiceSize(obj("sizeBytes" to 999)) == "999 B")
        check(formatFileChoiceSize(obj("size" to (640L shl 20))) == "640 MB")
        check(formatFileChoiceSize(obj("sizeBytes" to 0, "size" to 1536)) == "1.5 KB")
        check(formatFileChoiceSize(obj("sizeBytes" to "invalid", "size" to 512)) == "512 B")
        check(formatFileChoiceSize(obj("sizeBytes" to 0, "size" to 0)).isEmpty())
        check(formatFileChoiceSize(obj()).isEmpty())
        println("12 file choice size checks passed")
    }
}
