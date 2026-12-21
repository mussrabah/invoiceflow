package com.muss_coding.invoiceflow

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class InvoiceFlowBackendApplication

fun main(args: Array<String>) {
    runApplication<InvoiceFlowBackendApplication>(*args)
}
