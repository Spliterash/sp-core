package ru.spliterash.core.test

/** The beans every [SpCoreTest] context gets. */
@org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
class SpCoreTestConfiguration {
    @org.springframework.context.annotation.Bean
    @org.springframework.context.annotation.Primary
    fun spCoreMutableClock(): MutableClock = MutableClock()
}
