package uz.devlopers.payment.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MockPaymentProviderTest {

    private final MockPaymentProvider provider = new MockPaymentProvider();

    @Test
    void approvesNormalTokenWithReference() {
        PaymentProvider.ChargeResult result = provider.charge(100L, "UZS", "tok_success", "k1");
        assertThat(result.success()).isTrue();
        assertThat(result.providerReference()).startsWith("mock_");
    }

    @Test
    void declinesFailToken() {
        PaymentProvider.ChargeResult result = provider.charge(100L, "UZS", MockPaymentProvider.DECLINED_TOKEN, "k2");
        assertThat(result.success()).isFalse();
        assertThat(result.failureReason()).isEqualTo("CARD_DECLINED");
    }

    @Test
    void sameKeyReturnsTheFirstResultAndStatusFindsIt() {
        PaymentProvider.ChargeResult first = provider.charge(100L, "UZS", "tok_success", "k3");
        PaymentProvider.ChargeResult again = provider.charge(100L, "UZS", MockPaymentProvider.DECLINED_TOKEN, "k3");

        assertThat(again).isEqualTo(first);
        assertThat(provider.status("k3")).contains(first);
        assertThat(provider.status("never-sent")).isEmpty();
    }
}
