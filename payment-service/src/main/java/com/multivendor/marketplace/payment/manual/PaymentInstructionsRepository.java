package com.multivendor.marketplace.payment.manual;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentInstructionsRepository extends JpaRepository<PaymentInstructions, ManualMethod> {
}
