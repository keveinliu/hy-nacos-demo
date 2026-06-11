package com.example.demo.servicea.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.cloud.loadbalancer.core.ServiceInstanceListSupplier;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;

import reactor.core.publisher.Flux;

import java.util.List;
import java.util.stream.Collectors;

/**
 * LoadBalancer configuration for service-d.
 * Mirrors Dubbo's instance filtering: only selects instances with
 * metadata {@code protocol=http}, excluding Dubbo Triple instances.
 */
public class ServiceDLoadBalancerConfig {

    private static final Logger log = LoggerFactory.getLogger(ServiceDLoadBalancerConfig.class);

    @Bean
    public ServiceInstanceListSupplier discoveryClientServiceInstanceListSupplier(
            ConfigurableApplicationContext context) {

        ServiceInstanceListSupplier delegate = ServiceInstanceListSupplier.builder()
                .withBlockingDiscoveryClient()
                .withCaching()
                .build(context);

        return new ServiceInstanceListSupplier() {
            @Override
            public String getServiceId() {
                return delegate.getServiceId();
            }

            @Override
            public Flux<List<ServiceInstance>> get() {
                return delegate.get().map(instances -> {
                    List<ServiceInstance> httpOnly = instances.stream()
                            .filter(i -> "http".equals(i.getMetadata().get("protocol")))
                            .collect(Collectors.toList());
                    if (httpOnly.isEmpty()) {
                        // Fallback: if somehow no HTTP instances, return all
                        log.warn("No HTTP instances found for service-d, falling back to all {} instances",
                                instances.size());
                        return instances;
                    }
                    log.debug("Filtered service-d instances: {} total -> {} http-only",
                            instances.size(), httpOnly.size());
                    return httpOnly;
                });
            }
        };
    }
}
