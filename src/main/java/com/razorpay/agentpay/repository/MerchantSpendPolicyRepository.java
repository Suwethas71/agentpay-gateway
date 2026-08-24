package com.razorpay.agentpay.repository;

import com.razorpay.agentpay.model.entity.MerchantSpendPolicy;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface MerchantSpendPolicyRepository extends JpaRepository<MerchantSpendPolicy, String> {

    Optional<MerchantSpendPolicy> findByMerchantIdAndIsActiveTrue(String merchantId);
}
