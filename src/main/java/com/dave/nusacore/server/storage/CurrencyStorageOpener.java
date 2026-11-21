package com.dave.nusacore.server.storage;

import com.dave.nusacore.core.storage.sqlite.SqliteCurrencyRepository;

import java.nio.file.Path;
import java.util.concurrent.Executor;

@FunctionalInterface
interface CurrencyStorageOpener {
    CurrencyStorageSession open(Path database, String workerThreadName, Executor delivery);

    static CurrencyStorageOpener sqlite() {
        return (database, workerThreadName, delivery) -> {
            SqliteCurrencyRepository repository = SqliteCurrencyRepository.openAsync(database, workerThreadName);
            try {
                return new CurrencyStorageSession(database, repository, repository.openFuture(), delivery);
            } catch (RuntimeException | Error failure) {
                CurrencyStorageLifecycle.reapRepository(repository);
                throw failure;
            }
        };
    }
}
