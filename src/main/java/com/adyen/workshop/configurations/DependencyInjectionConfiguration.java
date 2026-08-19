package com.adyen.workshop.configurations;

import com.adyen.Client;
import com.adyen.Config;
import com.adyen.enums.Environment;
import com.adyen.service.checkout.PaymentsApi;
import com.adyen.service.checkout.RecurringApi;
import com.adyen.util.HMACValidator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DependencyInjectionConfiguration {

    private final ApplicationConfiguration applicationConfiguration;

    public DependencyInjectionConfiguration(ApplicationConfiguration applicationConfiguration) {
        this.applicationConfiguration = applicationConfiguration;
    }

    @Bean
    public Client client() {
        var config = new Config();
        config.setApiKey(applicationConfiguration.getAdyenApiKey());
        config.setEnvironment(Environment.TEST);
        return new Client(config);
    }

    @Bean
    public PaymentsApi paymentsApi() {
        return new PaymentsApi(client());
    }

    // Register RecurringApi to handle disabling/managing stored payment tokens
    @Bean
    public RecurringApi recurringApi() {
        return new RecurringApi(client());
    }

    @Bean
    public HMACValidator hmacValidator() {
        return new HMACValidator();
    }
}