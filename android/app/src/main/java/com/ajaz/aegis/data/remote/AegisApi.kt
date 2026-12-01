package com.ajaz.aegis.data.remote

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Url

/**
 * The full URL is passed on every call (@Url), so the server address stays configurable
 * at runtime. Retrofit only needs a syntactically valid base URL to be constructed;
 * see [com.ajaz.aegis.AppContainer]. It is never contacted.
 */
interface AegisApi {
    @POST
    suspend fun chat(@Url url: String, @Body body: ChatRequest): Response<ChatResponse>

    /** The backend answers GET with 405 JSON. That is a cheap "is the server up" check that does not call any AI provider. */
    /** Asks the server to consider one finished exchange for long-term memory (text only). */
    @POST
    suspend fun memory(@Url url: String, @Body body: ExtractRequest): Response<ResponseBody>

    @GET
    suspend fun ping(@Url url: String): Response<ResponseBody>
}
