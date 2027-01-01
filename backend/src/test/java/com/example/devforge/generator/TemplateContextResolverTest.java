package com.example.devforge.generator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.devforge.client.TemplateContextResolver;
import com.example.devforge.client.model.TemplateContext;
import com.example.devforge.dto.AppServiceCreationDto;
import com.example.devforge.exception.InvalidTemplateSelectionException;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TemplateContextResolverTest {

  private final TemplateContextResolver resolver = new TemplateContextResolver();

  @Test
  void shouldResolveKebabCaseServiceCorrectly() {
    AppServiceCreationDto dto =
        new AppServiceCreationDto("payment-service", "Handles payment checkout", UUID.randomUUID());

    TemplateContext context = resolver.resolve(dto);

    assertThat(context.serviceName()).isEqualTo("payment-service");
    assertThat(context.className()).isEqualTo("PaymentService");
    assertThat(context.packageName()).isEqualTo("com.devforge.paymentservice");
    assertThat(context.packagePath()).isEqualTo("com/devforge/paymentservice");
    assertThat(context.asMap()).containsEntry("CLASS_NAME", "PaymentService");
  }

  @Test
  void aBasePackageVariableReplacesTheDefault() {
    AppServiceCreationDto dto = new AppServiceCreationDto("orders", null, UUID.randomUUID());

    TemplateContext context = resolver.resolve(dto, Map.of("BASE_PACKAGE", "io.acme.shop"));

    assertThat(context.packageName()).isEqualTo("io.acme.shop.orders");
    assertThat(context.packagePath()).isEqualTo("io/acme/shop/orders");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "Com.Acme", "com..acme", "com.acme.", "1com", "com.new", "com-acme"})
  void invalidBasePackagesAreRejected(String basePackage) {
    AppServiceCreationDto dto = new AppServiceCreationDto("orders", null, UUID.randomUUID());

    assertThatThrownBy(() -> resolver.resolve(dto, Map.of("BASE_PACKAGE", basePackage)))
        .isInstanceOf(InvalidTemplateSelectionException.class)
        .hasMessageStartingWith("Base package");
  }
}
