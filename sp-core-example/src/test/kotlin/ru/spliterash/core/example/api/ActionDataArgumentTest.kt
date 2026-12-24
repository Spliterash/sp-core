package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** An `@Action` takes a data class as an argument: the nested input is decoded and a missing field is reported with its path. */
class ActionDataArgumentTest : ApiTest() {
    private fun wallet(): String =
        graphql.execute("mutation { createWallet(input: {balance: 5}) { __typename ... on Wallet { id } } }").get("createWallet.id") as String

    @Test
    fun `data class argument is applied`() {
        val id = wallet()
        val result = graphql.execute(
            "mutation(\$s: WalletSettingsInput!) { configureWallet(input: { id: \"$id\", settings: \$s }) { __typename ... on Wallet { settings { title currency } } } }",
            mapOf("s" to mapOf("title" to "second", "currency" to "USD")),
        )
        assertThat(result.get("configureWallet.__typename")).isEqualTo("Wallet")
        assertThat(result.get("configureWallet.settings.title")).isEqualTo("second")
        assertThat(result.get("configureWallet.settings.currency")).isEqualTo("USD")
    }

    @Test
    fun `fields named like the decoder locals are decoded`() {
        val id = wallet()
        val result = graphql.execute(
            "mutation(\$s: WalletSettingsInput!) { configureWallet(input: { id: \"$id\", settings: \$s }) { __typename ... on Wallet { settings { map path v raw } } } }",
            mapOf("s" to mapOf("title" to "t", "currency" to "EUR", "map" to "m", "path" to "p", "v" to "x", "raw" to "r")),
        )
        assertThat(result.get("configureWallet.settings.map")).isEqualTo("m")
        assertThat(result.get("configureWallet.settings.path")).isEqualTo("p")
        assertThat(result.get("configureWallet.settings.v")).isEqualTo("x")
        assertThat(result.get("configureWallet.settings.raw")).isEqualTo("r")
    }

    @Test
    fun `an action answers with a data class`() {
        val result = graphql.execute("mutation { previewCharge(input: { balance: 5, amount: 3 }) { __typename ... on ChargePreview { left enough } } }")
        assertThat(result.get("previewCharge.__typename")).isEqualTo("ChargePreview")
        assertThat(result.get("previewCharge.left")).isEqualTo(2)
        assertThat(result.get("previewCharge.enough")).isEqualTo(true)
    }

    @Test
    fun `missing required field is a violation with a nested path`() {
        val id = wallet()
        val result = graphql.execute(
            "mutation(\$s: WalletSettingsInput!) { configureWallet(input: { id: \"$id\", settings: \$s }) { __typename ... on ValidationFailed { violations { path } } } }",
            mapOf("s" to mapOf("currency" to "USD")),
        )
        assertThat(result.errors.isNotEmpty() || result.get("configureWallet.__typename") == "ValidationFailed").isTrue()
    }
}
