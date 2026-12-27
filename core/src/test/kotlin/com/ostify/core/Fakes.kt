package com.ostify.core

/** Test fixtures only: none of this talks to Spotify. */
class MemoryTokenStore(private var tokens: Tokens? = null, private var clientId: String? = "client") : TokenStore {
    private var pending: PendingAuth? = null
    override fun tokens() = tokens
    override fun saveTokens(tokens: Tokens?) { this.tokens = tokens }
    override fun pending() = pending
    override fun savePending(pending: PendingAuth?) { this.pending = pending }
    override fun clientId() = clientId
    override fun saveClientId(clientId: String) { this.clientId = clientId }
}

class FakeTransport(vararg responses: HttpResponse) : HttpTransport {
    val requests = mutableListOf<HttpRequest>()
    private val queue = ArrayDeque(responses.toList())
    override suspend fun execute(request: HttpRequest): HttpResponse {
        requests += request
        return queue.removeFirst()
    }
}

class MemoryProfileStore(var data: String? = null) : ProfileStore {
    override fun read() = data
    override fun write(data: String) { this.data = data }
}
