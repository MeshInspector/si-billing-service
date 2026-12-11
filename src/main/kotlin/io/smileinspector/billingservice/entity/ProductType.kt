package io.smileinspector.billingservice.entity

enum class ProductType {
    SUBSCRIPTION,
    ONE_TIME,
    PAY_AS_YOU_GO,
    TRIAL,
    BETA,
    ENTERPRISE;

    companion object {
        val PURCHASABLE: Set<ProductType> = setOf(SUBSCRIPTION, ONE_TIME)
        val ADMIN_MANAGED: Set<ProductType> = setOf(PAY_AS_YOU_GO, TRIAL, BETA, ENTERPRISE)
    }
}
