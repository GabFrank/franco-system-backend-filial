package com.franco.dev.config;

import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A Custom Bean processor for {@link RetryableDataSource datasource}
 * @author aroussi
 * @version %I% %G%
 */
@Slf4j
@Order(value = Ordered.HIGHEST_PRECEDENCE)
@Component
public class RetryableDatabasePostProcessor implements BeanPostProcessor, DisposableBean {

    private final List<DataSourceConReserva> conReserva = new CopyOnWriteArrayList<>();

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
        if(bean instanceof DataSource) {
            log.info("-----> configuring a retryable datasource for beanName = {}", beanName);
            return new RetryableDataSource(conReserva((DataSource) bean));
        }
        return bean;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        return bean;
    }

    private DataSource conReserva(DataSource dataSource) {
        if (!(dataSource instanceof HikariDataSource)) return dataSource;
        DataSourceConReserva envuelto = new DataSourceConReserva((HikariDataSource) dataSource);
        conReserva.add(envuelto);
        return envuelto;
    }

    @Override
    public void destroy() {
        conReserva.forEach(DataSourceConReserva::close);
    }
}
