package com.franco.dev.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.datasource.AbstractDataSource;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Evita que el pool se bloquee a si mismo (issue #323).
 * <p>
 * Con OpenEntityManagerInViewFilter un pedido retiene su conexion hasta terminar, y en el medio puede
 * pedir otra: los lectores por JdbcTemplate sin transaccion, y todo lo REQUIRES_NEW o NOT_SUPPORTED
 * dentro de una. Si tantos pedidos como conexiones hay en el pool hacen eso a la vez, cada uno espera
 * una conexion que solo podria liberar otro que tambien espera.
 * <p>
 * Por eso la primera conexion de un hilo sale del pool principal, la segunda de una reserva y la
 * tercera (o mas) de otra. Cada reserva tiene el tamanio del pool principal: los hilos que pueden
 * llegar a ella son como mucho los que ya tienen una conexion del nivel anterior, asi que siempre hay
 * una libre. Las reservas no guardan conexiones ociosas: sin anidamiento no abren ninguna.
 */
public class DataSourceConReserva extends AbstractDataSource implements AutoCloseable {

    private static final int RESERVAS = 2;
    private static final long OCIOSA_MS = 60_000;

    private final HikariDataSource principal;
    private final HikariDataSource[] reservas = new HikariDataSource[RESERVAS];
    private final ThreadLocal<AtomicInteger> tomadasPorElHilo = ThreadLocal.withInitial(AtomicInteger::new);

    /** {@code principal} ya tiene que tener su configuracion aplicada: las reservas la copian. */
    public DataSourceConReserva(HikariDataSource principal) {
        this.principal = principal;
        for (int i = 0; i < RESERVAS; i++) {
            // Con el constructor sin argumentos Hikari no se conecta hasta el primer pedido.
            HikariDataSource reserva = new HikariDataSource();
            principal.copyStateTo(reserva);
            reserva.setPoolName("reserva-" + (i + 1));
            reserva.setMinimumIdle(0);
            reserva.setIdleTimeout(OCIOSA_MS);
            reservas[i] = reserva;
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        AtomicInteger tomadas = tomadasPorElHilo.get();
        Connection conexion = origen(tomadas.get()).getConnection();
        tomadas.incrementAndGet();
        return (Connection) Proxy.newProxyInstance(DataSourceConReserva.class.getClassLoader(),
                new Class<?>[]{Connection.class}, new Conexion(conexion, tomadas));
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return principal.getConnection(username, password);
    }

    private HikariDataSource origen(int tomadas) {
        return tomadas <= 0 ? principal : reservas[Math.min(tomadas, RESERVAS) - 1];
    }

    /** Cierra solo las reservas; el pool principal es un bean y lo cierra Spring. */
    @Override
    public void close() {
        for (HikariDataSource reserva : reservas) reserva.close();
    }

    /** Descuenta la conexion del hilo que la tomo, aunque la cierre otro y una sola vez. */
    private static final class Conexion implements InvocationHandler {
        private final Connection real;
        private final AtomicInteger tomadas;
        private final AtomicBoolean devuelta = new AtomicBoolean();

        private Conexion(Connection real, AtomicInteger tomadas) {
            this.real = real;
            this.tomadas = tomadas;
        }

        @Override
        public Object invoke(Object proxy, Method metodo, Object[] args) throws Throwable {
            switch (metodo.getName()) {
                case "equals":
                    return proxy == args[0];
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "close":
                    try {
                        return invocar(metodo, args);
                    } finally {
                        if (devuelta.compareAndSet(false, true)) tomadas.decrementAndGet();
                    }
                default:
                    return invocar(metodo, args);
            }
        }

        private Object invocar(Method metodo, Object[] args) throws Throwable {
            try {
                return metodo.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getTargetException();
            }
        }
    }
}
