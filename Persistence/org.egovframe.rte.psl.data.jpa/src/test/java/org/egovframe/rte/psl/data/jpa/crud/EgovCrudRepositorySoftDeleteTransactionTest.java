package org.egovframe.rte.psl.data.jpa.crud;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.egovframe.rte.psl.data.jpa.audit.MdcAuditingConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 식별자로 논리 삭제할 때의 행 잠금과 트랜잭션 경계를 검증한다.
 *
 * <p>HSQLDB 의 MVCC 는 {@code for update} 를 지정해도 행을 잠그지 않으므로, 여기서는 잠금 요청 여부를 확인한다.</p>
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = MdcAuditingConfiguration.class)
class EgovCrudRepositorySoftDeleteTransactionTest {

    @Autowired
    private EmployeeRepository repository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void rowIsLockedUntilTheDeletionIsCommitted() {
        Integer id = repository.save(new Employee("홍길동", "총무과")).getId();
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                assertEquals(LockModeType.PESSIMISTIC_WRITE, entityManager.getLockMode(repository.softDeleteById(id))));
        assertTrue(repository.findById(id).orElseThrow().isDeleted());
    }

    @Test
    void deletionWithoutCallerTransactionIsCommitted() {
        Integer id = repository.save(new Employee("이영희", "감사과")).getId();
        assertTrue(repository.softDeleteById(id).isDeleted());
        assertTrue(repository.findById(id).orElseThrow().isDeleted());
    }

    @Test
    void missingIdDoesNotRequestRowLock() {
        List<String> calls = new ArrayList<>();
        EmployeeRepository recording = (EmployeeRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{EmployeeRepository.class}, (proxy, method, args) -> {
                    if (method.isDefault()) {
                        return InvocationHandler.invokeDefault(proxy, method, args);
                    }
                    calls.add(method.getName());
                    return method.invoke(repository, args);
                });
        assertThrows(IllegalArgumentException.class, () -> recording.softDeleteById(-999));
        assertEquals(List.of("existsById"), calls);
    }

    @Test
    void handledMissingIdDoesNotRollBackTheCaller() {
        Integer id = new TransactionTemplate(transactionManager).execute(status -> {
            Integer saved = repository.save(new Employee("김철수", "기획과")).getId();
            assertThrows(InvalidDataAccessApiUsageException.class, () -> repository.softDeleteById(-999));
            return saved;
        });
        assertEquals("기획과", repository.findById(id).orElseThrow().getDept());
    }
}
