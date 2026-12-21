package com.muss_coding.invoiceflow

import org.springframework.boot.fromApplication
import org.springframework.boot.with


fun main(args: Array<String>) {
    fromApplication<InvoiceFlowBackendApplication>().with(TestcontainersConfiguration::class).run(*args)
}
