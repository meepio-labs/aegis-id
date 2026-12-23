package com.meepio.middleware.aegis.id.mybatis;

import com.meepio.middleware.aegis.id.core.AegisIdException;
import com.meepio.middleware.aegis.id.core.layout.IdLayout;
import com.meepio.middleware.aegis.id.core.layout.IdMode;
import com.meepio.middleware.aegis.id.core.model.Scene;
import com.meepio.middleware.aegis.id.core.model.SceneStatus;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceState;
import com.meepio.middleware.aegis.id.core.model.StrictSequenceStatus;
import org.apache.ibatis.session.SqlSessionFactory;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.Before;
import org.junit.Test;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

/**
 * 严格连号 MyBatis 实现的事务语义测试。
 *
 * <p>重点不是吞吐，而是证明：编号推进必须与业务事务同生共死；
 * 没有事务、业务回滚、场景关闭或误走通用号段路径时都必须显式失败。</p>
 */
public class MyBatisStrictContiguousIdServiceTest {
    private MyBatisAegisIdAuthority authority;
    private MyBatisStrictContiguousIdService service;
    private TransactionTemplate transactionTemplate;

    @Before
    public void setUp() throws Exception {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:aegis_id_strict_test;"
                + "DB_CLOSE_DELAY=-1;NON_KEYWORDS=END,START");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        Connection connection = dataSource.getConnection();
        try {
            connection.createStatement().execute("DROP ALL OBJECTS");
            ScriptUtils.executeSqlScript(connection, new EncodedResource(
                    new FileSystemResource("src/main/resources/schema-h2.sql"),
                    StandardCharsets.UTF_8.name()));
        } finally {
            connection.close();
        }

        SqlSessionFactoryBean factoryBean = new SqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        SqlSessionFactory sessionFactory = factoryBean.getObject();
        SqlSessionTemplate sessionTemplate = new SqlSessionTemplate(sessionFactory);
        transactionTemplate = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource));
        authority = new MyBatisAegisIdAuthority(sessionTemplate, transactionTemplate);
        service = new MyBatisStrictContiguousIdService(sessionTemplate);
    }

    @Test
    public void shouldAllocateContiguousIdsInsideBusinessTransaction() {
        authority.createScene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "finance");

        long first = transactionTemplate.execute(status -> service.nextId("invoice"));
        long second = transactionTemplate.execute(status -> service.nextId("invoice"));

        assertEquals(0L, first);
        assertEquals(1L, second);
    }

    @Test
    public void shouldRollbackSequenceWhenBusinessTransactionRollsBack() {
        authority.createScene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "finance");

        try {
            transactionTemplate.execute(status -> {
                service.nextId("invoice");
                throw new IllegalStateException("business rollback");
            });
            fail("business exception should roll back the transaction");
        } catch (IllegalStateException expected) {
            // 业务异常必须连同编号推进一起回滚。
        }

        long next = transactionTemplate.execute(status -> service.nextId("invoice"));
        assertEquals(0L, next);
    }

    @Test
    public void shouldRejectAllocationWithoutTransaction() {
        authority.createScene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "finance");

        try {
            service.nextId("invoice");
            fail("strict allocation must require a business transaction");
        } catch (AegisIdException expected) {
            // 独立提交会破坏“业务提交成功才连续”的承诺。
        }
    }

    @Test
    public void shouldRejectStrictSceneOnGeneralSlotPath() {
        authority.createScene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "finance");

        try {
            authority.createSlot("invoice", 0, 1L, 1L, "owner");
            fail("strict scene must not enter the general slot path");
        } catch (AegisIdException expected) {
            // 严格连号与通用号段是两条互斥链路。
        }
        try {
            authority.authorize("invoice", 0, "R-001", 100L,
                    "owner", "fp-001");
            fail("strict scene must not authorize a general range");
        } catch (AegisIdException expected) {
            // 严格场景不允许 Redis/号段授权。
        }
    }

    @Test
    public void shouldCloseSceneAndRejectFurtherAllocation() {
        authority.createScene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "finance");

        transactionTemplate.execute(status -> {
            service.nextId("invoice");
            service.closeScene("invoice");
            return null;
        });

        try {
            transactionTemplate.execute(status -> service.nextId("invoice"));
            fail("closed scene must reject strict allocation");
        } catch (AegisIdException expected) {
            // 关闭后的场景只能审计，不能继续发号。
        }
    }

    @Test
    public void shouldExposeStrictSequenceStateAndCloseItConsistently() {
        authority.createScene("invoice", IdMode.STRICT_CONTIGUOUS,
                IdLayout.V1_SLOT8_SEQ55, 0L, "finance");
        transactionTemplate.execute(status -> service.nextId("invoice"));

        StrictSequenceState active = service.getSequence("invoice");
        assertEquals(1L, active.getCurrentSeq());
        assertEquals(IdLayout.V1_SLOT8_SEQ55.maxSequence(), active.getMaxSeq());
        assertEquals(StrictSequenceStatus.ACTIVE, active.getStatus());

        // 通用控制面关闭场景时，场景行和独立序列行必须同事务变为 CLOSED。
        authority.closeScene("invoice");

        StrictSequenceState closed = service.getSequence("invoice");
        assertEquals(StrictSequenceStatus.CLOSED, closed.getStatus());
        assertEquals(SceneStatus.CLOSED, authority.getScene("invoice").getStatus());
    }
}
