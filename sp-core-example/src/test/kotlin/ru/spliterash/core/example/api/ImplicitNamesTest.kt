package ru.spliterash.core.example.api

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import ru.spliterash.core.graphql.ConstraintCatalogVerifier
import java.util.UUID

/** Entities with no explicit table, foreign key, unique or index name: the names come from the naming strategy and the catalog knows them. */
class ImplicitNamesTest : ApiTest() {
    @Autowired
    lateinit var verifier: ConstraintCatalogVerifier

    private val createParcel = "mutation(\$i: CreateParcelInput!) { createParcel(input: \$i) { __typename ... on ValidationFailed { violations { path code } } } }"

    private fun warehouse(name: String): String =
        graphql.execute("mutation(\$i: CreateWarehouseInput!) { createWarehouse(input: \$i) { ... on Warehouse { id } } }", mapOf("i" to mapOf("name" to name))).get("createWarehouse.id") as String

    private fun parcel(warehouse: String, region: String = "r", code: String = "c", label: String = "l", barcode: String = "b", spare: String? = null) =
        graphql.execute(
            createParcel,
            mapOf("i" to mapOf("region" to region, "code" to code, "label" to label, "barcode" to barcode, "warehouseId" to warehouse, "spareId" to spare)),
        )


    private fun databaseConstraints(): Set<String> = dataSource.connection.use { c ->
        c.createStatement().executeQuery("select conname from pg_constraint where conrelid in ('parcel'::regclass, 'warehouse'::regclass)").use { rs ->
            generateSequence { if (rs.next()) rs.getString(1) else null }.toSet()
        }
    }

    private fun indexes(): Set<String> = dataSource.connection.use { c ->
        c.createStatement().executeQuery("select indexname from pg_indexes where tablename = 'parcel'").use { rs ->
            generateSequence { if (rs.next()) rs.getString(1) else null }.toSet()
        }
    }

    @Test
    fun `the names are the deterministic ones and the catalog agrees with the database`() {
        assertThat(databaseConstraints()).contains("parcel_barcode_key", "parcel_region_code_key", "parcel_region_label_key", "fk_parcel_warehouse_id", "parcel_spare_id_key", "fk_parcel_spare_id")
        assertThat(indexes()).contains("idx_parcel_label")
        assertThat(verifier.problems()).isEmpty()
    }

    @Test
    fun `every kind of duplicate is a violation of its fields`() {
        val w = warehouse("w")
        val w2 = warehouse("w2")
        assertThat(parcel(w, spare = w2).get("createParcel.__typename")).isEqualTo("Parcel")

        fun violation(r: ru.spliterash.core.test.GraphQlResult): Pair<List<Any?>, Any?> {
            assertThat(r.get("createParcel.__typename")).describedAs(r.toString()).isEqualTo("ValidationFailed")
            return (0..1).map { r.get("createParcel.violations.$it.path") }.filterNotNull() to r.get("createParcel.violations.0.code")
        }
        // @Column(unique = true)
        assertThat(violation(parcel(w, region = "r2", code = "c2", label = "l2", spare = null))).isEqualTo(listOf<Any?>(listOf("barcode")) to "unique")
        // unnamed @UniqueConstraint over two columns
        assertThat(violation(parcel(w, label = "l3", barcode = "b3"))).isEqualTo(listOf<Any?>(listOf("region"), listOf("code")) to "unique")
        // @JoinColumn(unique = true)
        assertThat(violation(parcel(w, region = "r4", code = "c4", label = "l4", barcode = "b4", spare = w2))).isEqualTo(listOf<Any?>(listOf("spareId")) to "unique")
    }

    @Test
    fun `a missing reference is a violation of the reference field`() {
        val r = parcel(UUID.randomUUID().toString())
        assertThat(r.get("createParcel.violations.0.path")).describedAs(r.toString()).isEqualTo(listOf("warehouseId"))
        assertThat(r.get("createParcel.violations.0.code")).isEqualTo("reference.notFound")
    }
}
