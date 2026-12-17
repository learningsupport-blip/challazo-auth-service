package com.challazo.auth.config;

import org.springframework.boot.transaction.autoconfigure.TransactionManagerCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;

/**
 * The outermost transaction decides whether to roll back, from the exception that reaches it.
 *
 * <p>Several services (sign-up, profile, login, OTP) are {@code @Transactional(noRollbackFor =
 * AppException.class)} so a business error can still save what it must, such as a failed OTP
 * attempt or a revoked refresh token. They call read-only services (products, campuses, ...) that
 * throw AppException too. By default an exception leaving such an inner, joined transaction marks
 * the whole transaction rollback-only; the outer service then commits because of noRollbackFor,
 * and Spring throws UnexpectedRollbackException: a 500 instead of the 4xx. With this switched off,
 * the inner call no longer dooms the transaction. Services without noRollbackFor still roll back
 * on any exception, as before.
 */
@Configuration(proxyBeanMethods = false)
public class TransactionConfig {

    @Bean
    TransactionManagerCustomizer<AbstractPlatformTransactionManager> outerTransactionDecides() {
        return new TransactionManagerCustomizer<>() {
            @Override
            public void customize(AbstractPlatformTransactionManager transactionManager) {
                transactionManager.setGlobalRollbackOnParticipationFailure(false);
            }
        };
    }
}
