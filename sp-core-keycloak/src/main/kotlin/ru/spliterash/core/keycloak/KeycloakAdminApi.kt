package ru.spliterash.core.keycloak

import retrofit2.Call
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import java.util.UUID

internal interface KeycloakAdminApi {
    @FormUrlEncoded
    @POST("realms/{realm}/protocol/openid-connect/token")
    fun clientCredentialsToken(
        @Path("realm") realm: String,
        @Field("grant_type") grantType: String = "client_credentials",
        @Field("client_id") clientId: String,
        @Field("client_secret") clientSecret: String,
        @Field("scope") scope: String?,
    ): Call<KeycloakTokenResponse>

    @GET("admin/realms/{realm}/users/{id}")
    fun findUser(
        @Path("realm") realm: String,
        @Path("id") id: UUID,
        @Header("Authorization") authorization: String,
    ): Call<KeycloakUserRepresentation>

    @POST("admin/realms/{realm}/users/{id}/logout")
    fun logoutUser(
        @Path("realm") realm: String,
        @Path("id") id: UUID,
        @Header("Authorization") authorization: String,
    ): Call<Unit>
}
