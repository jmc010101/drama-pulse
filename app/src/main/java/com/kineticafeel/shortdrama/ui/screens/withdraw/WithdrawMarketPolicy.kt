package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.config.AppMarket

/**
 * 地区到收款渠道的显式映射。渠道只决定账号表单；是否以及向哪个国家真实出款由
 * AppMarket.payoutRoute 决定。新增地区必须在这里选择渠道，不能默认落入美国。
 * DEFAULT 保留美元 / PayPal 本地审核，不拥有支付服务路由。
 */
internal val AppMarket.paymentMethod: WithdrawPaymentMethod
    get() = when (this) {
        AppMarket.BRAZIL -> WithdrawPaymentMethod.PIX
        AppMarket.INDONESIA -> WithdrawPaymentMethod.INDONESIA_WALLET
        AppMarket.UNITED_STATES -> WithdrawPaymentMethod.TREMENDOUS
        AppMarket.DEFAULT -> WithdrawPaymentMethod.PAYPAL
        else -> WithdrawPaymentMethod.LOCAL
    }

