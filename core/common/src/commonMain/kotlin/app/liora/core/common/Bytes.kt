package app.liora.core.common

/** Batches and copies are JSON, which gzip shrinks to a fraction. */
expect fun gzip(bytes: ByteArray): ByteArray

expect fun gunzip(bytes: ByteArray): ByteArray

expect fun sha256(bytes: ByteArray): ByteArray

/** Proves that whoever made it from [message] has the [key], without showing the key. */
expect fun hmacSha256(
    key: ByteArray,
    message: ByteArray,
): ByteArray
