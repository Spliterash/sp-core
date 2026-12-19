package ru.spliterash.core.gradle.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ManifestWriterTest {
    @Test
    fun `manifest matches the reference`() {
        val operations = listOf(
            OperationErrors(EntryPoint(OperationKind.ACTION, null, MethodRef("app/BalanceActions", "zeroing", "()V")), emptySet()),
            mutation("buy", setOf("app/NotFoundException", "app/NoMoneyException")),
        )
        val json = ManifestWriter.write("0.1.0", operations, errorInfos("app/NotFoundException", "app/NoMoneyException"))
        assertEquals(
            "{\"format\":1,\"spCoreVersion\":\"0.1.0\",\"operations\":[" +
                "{\"kind\":\"MUTATION\",\"field\":\"buy\",\"entry\":\"app/Controller.buy()Lapp/Result;\",\"errors\":[\"NoMoney\",\"NotFound\"]}," +
                "{\"kind\":\"ACTION\",\"field\":null,\"entry\":\"app/BalanceActions.zeroing()V\",\"errors\":[]}]," +
                "\"errors\":[" +
                "{\"type\":\"NoMoney\",\"class\":\"app.NoMoneyException\",\"category\":\"DOMAIN\"}," +
                "{\"type\":\"NotFound\",\"class\":\"app.NotFoundException\",\"category\":\"COMMON\"}]}\n",
            json,
        )
    }

    @Test
    fun `two writes of the same input are identical`() {
        val ops = listOf(mutation("b"), mutation("a"))
        assertEquals(ManifestWriter.write("1", ops, emptyMap()), ManifestWriter.write("1", ops.reversed(), emptyMap()))
    }
}
