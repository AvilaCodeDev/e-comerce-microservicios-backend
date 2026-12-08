package com.tienda.compras;

import jakarta.ws.rs.ApplicationPath;
import org.glassfish.jersey.jackson.JacksonFeature;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.spi.Container;
import org.glassfish.jersey.server.spi.ContainerLifecycleListener;

@ApplicationPath("/")
public class ComprasApplication extends ResourceConfig {

    /** Constructor que usa Tomcat: la configuración sale del entorno. */
    public ComprasApplication() {
        this(Config.fromEnv());
    }

    public ComprasApplication(Config config) {
        Database db = new Database(config);
        register(JacksonFeature.withoutExceptionMappers());
        register(JsonConfig.class);
        register(ErroresMapper.class);
        register(new ComprasResource(new ExistenciasRepository(db), new CarritoRepository(db),
                new UsuariosClient(config.usuariosUrl()), new ArticulosClient(config.articulosUrl())));
        register(new ContainerLifecycleListener() {
            @Override
            public void onStartup(Container container) {}

            @Override
            public void onReload(Container container) {}

            @Override
            public void onShutdown(Container container) {
                db.close();
            }
        });
    }
}
