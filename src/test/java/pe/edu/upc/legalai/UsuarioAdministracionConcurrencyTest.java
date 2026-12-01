package pe.edu.upc.legalai;

import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.upc.legalai.dtos.request.*;
import pe.edu.upc.legalai.entities.*;
import pe.edu.upc.legalai.repositories.*;
import pe.edu.upc.legalai.servicesimplements.*;
import pe.edu.upc.legalai.servicesinterfaces.*;
import javax.sql.DataSource;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// Explicit in-memory configuration: never loads application.properties, dotenv or real databases.
class UsuarioAdministracionConcurrencyTest {
    @Configuration @EnableTransactionManagement @EnableMethodSecurity
    @EnableJpaRepositories(basePackageClasses = IUsuarioRepository.class,
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE,
                    classes = {IUsuarioRepository.class, IRolRepository.class, IAuditLogRepository.class}))
    @Import(UsuarioServiceImplement.class)
    static class Config {
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:admin-" + UUID.randomUUID()
                    + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000", "sa", "");
        }
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source) {
            var factory = new LocalContainerEntityManagerFactoryBean(); factory.setDataSource(source);
            factory.setPackagesToScan("pe.edu.upc.legalai.entities");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop")); return factory;
        }
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory factory) { return new JpaTransactionManager(factory); }
        @Bean PasswordEncoder encoder() { return new BCryptPasswordEncoder(4); }
        @Bean AuditLogService audit(IAuditLogRepository repo) { return spy(new AuditLogServiceImpl(repo)); }
    }
    AnnotationConfigApplicationContext context;
    IUsuarioRepository users;
    IRolRepository roles;
    IUsuarioService service;
    TransactionTemplate tx;
    Long firstId, secondId, lawyerId;
    @BeforeEach void setup() {
        context = new AnnotationConfigApplicationContext(Config.class);
        users = context.getBean(IUsuarioRepository.class); roles = context.getBean(IRolRepository.class);
        service = context.getBean(IUsuarioService.class);
        tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        tx.executeWithoutResult(status -> {
            Rol admin = new Rol(); admin.setName("ADMIN"); roles.saveAndFlush(admin);
            Rol lawyer = new Rol(); lawyer.setName("LAWYER"); lawyerId = roles.saveAndFlush(lawyer).getRoleId();
            firstId = create("first@example.com", admin); secondId = create("second@example.com", admin);
        });
    }
    Long create(String email, Rol role) {
        Usuario u = new Usuario(); u.setEmail(email); u.setFullName("Administrador");
        u.setPasswordHash("test-hash"); u.setRol(role); return users.saveAndFlush(u).getUserId();
    }
    @AfterEach void close() { SecurityContextHolder.clearContext(); context.close(); }
    void authenticate(String email) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                email, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
    }
    @Test void degradacionesConcurrentesConservanUnAdministradorYRevalidanActor() throws Exception {
        CountDownLatch firstBeforeCommit = new CountDownLatch(1), releaseCommit = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        AuditLogService audit = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(context.getBean(AuditLogService.class));
        doAnswer(inv -> {
            inv.callRealMethod(); firstBeforeCommit.countDown();
            if (!releaseCommit.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timeout del test");
            return null;
        }).when(audit).registrar(any(), eq("CHANGE_USER_ROLE"), anyString(), anyLong(), anyString());
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> first = executor.submit(() -> {
                authenticate("first@example.com");
                try { service.cambiarRol(secondId, new UsuarioRoleUpdateRequestDTO(lawyerId)); }
                finally { SecurityContextHolder.clearContext(); }
            });
            try {
                assertTrue(firstBeforeCommit.await(5, TimeUnit.SECONDS));
                Future<?> second = executor.submit(() -> {
                    authenticate("second@example.com"); secondStarted.countDown();
                    try { service.cambiarRol(firstId, new UsuarioRoleUpdateRequestDTO(lawyerId)); }
                    finally { SecurityContextHolder.clearContext(); }
                });
                assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
                assertThrows(TimeoutException.class, () -> second.get(200, TimeUnit.MILLISECONDS));
                releaseCommit.countDown(); first.get(5, TimeUnit.SECONDS);
                ExecutionException failure = assertThrows(ExecutionException.class, () -> second.get(5, TimeUnit.SECONDS));
                assertInstanceOf(AccessDeniedException.class, failure.getCause());
                tx.executeWithoutResult(status -> {
                    assertEquals(1, users.countByRolNameAndStatus("ADMIN", "ACTIVE"));
                    assertEquals("ADMIN", users.findById(firstId).orElseThrow().getRol().getName());
                    assertEquals("LAWYER", users.findById(secondId).orElseThrow().getRol().getName());
                    assertEquals(1, context.getBean(IAuditLogRepository.class).count());
                });
            } finally { releaseCommit.countDown(); }
        }
    }
    @Test void falloDeAuditoriaRevierteCambioDeRol() {
        authenticate("first@example.com");
        AuditLogService audit = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(context.getBean(AuditLogService.class));
        doThrow(new IllegalStateException("Fallo simulado de auditoria")).when(audit)
                .registrar(any(), anyString(), anyString(), anyLong(), anyString());
        assertThrows(IllegalStateException.class, () -> service.cambiarRol(secondId, new UsuarioRoleUpdateRequestDTO(lawyerId)));
        tx.executeWithoutResult(status -> assertEquals("ADMIN", users.findById(secondId).orElseThrow().getRol().getName()));
    }
    @Test void correoInactivoExistenteSeRechazaSinCrearOtroUsuario() {
        tx.executeWithoutResult(status -> {
            Usuario u = users.findById(secondId).orElseThrow(); u.setStatus("INACTIVE"); users.saveAndFlush(u);
        });
        authenticate("first@example.com");
        assertThrows(pe.edu.upc.legalai.exceptions.DuplicateResourceException.class,
                () -> service.registrar(new UsuarioCreateRequestDTO("Otra", "SECOND@example.com", "ClaveEjemplo123", lawyerId)));
        assertEquals(2, users.count());
    }
}
