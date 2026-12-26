package android.security.keystore

/** Compile-time only: logins are saved by [tv.ghostcable.desktop.Vault] here, and Secrets' own encryption is never called. */
object KeyProperties {
    const val KEY_ALGORITHM_AES = "AES"; const val PURPOSE_ENCRYPT = 1; const val PURPOSE_DECRYPT = 2
    const val BLOCK_MODE_GCM = "GCM"; const val ENCRYPTION_PADDING_NONE = "NoPadding"
}
class KeyGenParameterSpec : java.security.spec.AlgorithmParameterSpec {
    class Builder(alias: String, purposes: Int) {
        fun setBlockModes(m: String) = this
        fun setEncryptionPaddings(p: String) = this
        fun setKeySize(n: Int) = this
        fun build() = KeyGenParameterSpec()
    }
}
