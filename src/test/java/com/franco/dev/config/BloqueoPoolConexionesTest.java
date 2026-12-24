package com.franco.dev.config;

import com.franco.dev.domain.productos.PrecioPorSucursal;
import com.franco.dev.service.productos.PrecioClienteFuente;
import com.franco.dev.service.productos.PrecioEspecialFuente;
import com.franco.dev.service.productos.PrecioEspecialLector;
import com.franco.dev.service.productos.PrecioReservadoCache;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.Mockito;
import org.mockito.stubbing.Answer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewFilter;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Issue #323: con tantos pedidos simultaneos como conexiones tiene el pool, cada uno retiene la de
 * Hibernate y pide otra por JdbcTemplate, que nadie puede liberar.
 * <p>
 * HikariCP, Hibernate, el filtro y los lectores son los de produccion; solo el driver es simulado.
 */
@Timeout(60)
public class BloqueoPoolConexionesTest {

    private static final int POOL = 10;
    private static final long PRECIO_ID = 10L;
    private static final double PRECIO_GLOBAL = 6000;
    private static final double PRECIO_ESPECIAL = 5000;

    private HikariDataSource pool;
    private RetryableDatabasePostProcessor postProcessor;
    private JpaTransactionManager transacciones;
    private LocalContainerEntityManagerFactoryBean emfBean;
    private EntityManager em;
    private JdbcTemplate jdbc;
    private OpenEntityManagerInViewFilter filtro;

    @BeforeEach
    public void setUp() {
        HikariConfig config = new HikariConfig();
        config.setDataSource(driverSimulado());
        config.setMaximumPoolSize(POOL);
        // En produccion son 30 s por intento; el bloqueo es el mismo, solo se espera menos.
        config.setConnectionTimeout(1000);
        pool = new HikariDataSource(config);
        // El mismo envoltorio que recibe el DataSource de la aplicacion al arrancar.
        postProcessor = new RetryableDatabasePostProcessor();
        DataSource dataSource = (DataSource) postProcessor.postProcessBeforeInitialization(pool, "dataSource");

        HibernateJpaVendorAdapter hibernate = new HibernateJpaVendorAdapter();
        hibernate.setDatabasePlatform("org.hibernate.dialect.PostgreSQLDialect");
        emfBean = new LocalContainerEntityManagerFactoryBean();
        emfBean.setDataSource(dataSource);
        emfBean.setJpaVendorAdapter(hibernate);
        emfBean.setPackagesToScan("com.franco.dev.config.sinentidades");
        emfBean.setJpaPropertyMap(Collections.singletonMap("hibernate.temp.use_jdbc_metadata_defaults", "false"));
        emfBean.afterPropertiesSet();

        EntityManagerFactory emf = emfBean.getObject();
        em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        jdbc = new JdbcTemplate(dataSource);
        transacciones = new JpaTransactionManager(emf);
        transacciones.setDataSource(dataSource);
        transacciones.setJpaDialect(hibernate.getJpaDialect());
        filtro = new OpenEntityManagerInViewFilter() {
            @Override
            protected EntityManagerFactory lookupEntityManagerFactory() {
                return emf;
            }
        };
    }

    @AfterEach
    public void tearDown() {
        if (emfBean != null) emfBean.destroy();
        if (postProcessor != null) postProcessor.destroy();
        if (pool != null) pool.close();
    }

    /** La premisa del bloqueo: la conexion de Hibernate no vuelve al pool hasta que termina el pedido. */
    @Test
    public void elPedidoRetieneSuConexionHastaTerminar() throws Exception {
        int durante = enUnPedido(() -> {
            leerPorJpa();
            return pool.getHikariPoolMXBean().getActiveConnections();
        });
        assertEquals(1, durante);
        assertEquals(0, pool.getHikariPoolMXBean().getActiveConnections());
    }

    @Test
    public void unPedidoSoloAplicaElPrecioEspecial() throws Exception {
        assertEquals(Collections.singletonList(PRECIO_ESPECIAL), pedidosSimultaneos(1, this::precioQueVeElPos));
    }

    @Test
    public void conElPoolLlenoTodosLosPedidosAplicanElPrecioEspecial() throws Exception {
        assertEquals(Collections.nCopies(POOL, PRECIO_ESPECIAL), pedidosSimultaneos(POOL, this::precioQueVeElPos));
    }

    @Test
    public void conElPoolLlenoSeLeenLosPreciosReservados() throws Exception {
        PrecioReservadoCache cache = new PrecioReservadoCache(new PrecioClienteFuente(jdbc));
        Map<Long, Set<Long>> esperado = Collections.singletonMap(PRECIO_ID, Collections.singleton(55L));
        assertEquals(Collections.nCopies(POOL, esperado), pedidosSimultaneos(POOL, cache::snapshot));
    }

    /**
     * Sesion, roles, moneda por modulo, facturacion y sorteos piden otra conexion desde adentro de
     * una transaccion (REQUIRES_NEW / NOT_SUPPORTED), y algunos una tercera.
     */
    @Test
    public void conElPoolLlenoSePuedenAnidarTresConexiones() throws Exception {
        List<Integer> resultado = pedidosSimultaneos(POOL, () ->
                nueva().execute(a -> {
                    leerPorJpa();
                    return nueva().execute(b -> {
                        leerPorJpa();
                        return nueva().execute(c -> {
                            leerPorJpa();
                            return 1;
                        });
                    });
                }));
        assertEquals(Collections.nCopies(POOL, 1), resultado);
    }

    private TransactionTemplate nueva() {
        TransactionTemplate tx = new TransactionTemplate(transacciones);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx;
    }

    private Double precioQueVeElPos() {
        MockEnvironment env = new MockEnvironment().withProperty("sucursalId", "7");
        PrecioEspecialLector lector = new PrecioEspecialLector(new PrecioEspecialFuente(jdbc), env);
        PrecioPorSucursal global = new PrecioPorSucursal();
        global.setId(PRECIO_ID);
        global.setPrecio(PRECIO_GLOBAL);
        return lector.aplicar(Collections.singletonList(global)).get(0).getPrecio();
    }

    /** Cada pedido lee por JPA, espera a que todos hayan leido y recien entonces sigue con {@code despues}. */
    private <T> List<T> pedidosSimultaneos(int cantidad, Callable<T> despues) throws Exception {
        CyclicBarrier todosLeyeron = new CyclicBarrier(cantidad);
        ExecutorService hilos = Executors.newFixedThreadPool(cantidad);
        try {
            List<Future<T>> pedidos = new ArrayList<>();
            for (int i = 0; i < cantidad; i++) {
                pedidos.add(hilos.submit(() -> enUnPedido(() -> {
                    leerPorJpa();
                    todosLeyeron.await(10, TimeUnit.SECONDS);
                    return despues.call();
                })));
            }
            List<T> resultados = new ArrayList<>();
            for (Future<T> pedido : pedidos) resultados.add(pedido.get(40, TimeUnit.SECONDS));
            return resultados;
        } finally {
            hilos.shutdownNow();
        }
    }

    private <T> T enUnPedido(Callable<T> cuerpo) throws Exception {
        List<T> resultado = new ArrayList<>();
        filtro.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), (req, res) -> {
            try {
                resultado.add(cuerpo.call());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        return resultado.get(0);
    }

    private void leerPorJpa() {
        em.createNativeQuery("select 1").getResultList();
    }

    private static DataSource driverSimulado() {
        return Mockito.mock(DataSource.class, (Answer<Object>) i ->
                i.getMethod().getReturnType() == Connection.class ? conexion()
                        : Mockito.RETURNS_DEFAULTS.answer(i));
    }

    private static Connection conexion() {
        return Mockito.mock(Connection.class, (Answer<Object>) i -> {
            switch (i.getMethod().getName()) {
                case "isValid":
                case "getAutoCommit":
                    return true;
                case "prepareStatement":
                    return sentencia(i.getArgument(0));
                default:
                    return Mockito.RETURNS_DEFAULTS.answer(i);
            }
        });
    }

    private static PreparedStatement sentencia(String sql) {
        return Mockito.mock(PreparedStatement.class, (Answer<Object>) i ->
                i.getMethod().getName().equals("executeQuery") ? filas(sql) : Mockito.RETURNS_DEFAULTS.answer(i));
    }

    private static ResultSet filas(String sql) {
        boolean conFila = sql.contains("precio_especial_sucursal") || sql.contains("precio_cliente");
        int[] leidas = {0};
        return Mockito.mock(ResultSet.class, (Answer<Object>) i -> {
            String metodo = i.getMethod().getName();
            if (metodo.equals("next")) return conFila && leidas[0]++ == 0;
            if (metodo.equals("getMetaData")) return Mockito.mock(ResultSetMetaData.class);
            if (metodo.startsWith("get") && i.getArguments().length > 0 && i.getArgument(0) instanceof String) {
                switch ((String) i.getArgument(0)) {
                    case "id": return 1L;
                    case "precio_id": return PRECIO_ID;
                    case "presentacion_id": return 50L;
                    case "cliente_id": return 55L;
                    case "precio": return PRECIO_ESPECIAL;
                    case "activo": return true;
                    default: return Mockito.RETURNS_DEFAULTS.answer(i);
                }
            }
            return Mockito.RETURNS_DEFAULTS.answer(i);
        });
    }
}
