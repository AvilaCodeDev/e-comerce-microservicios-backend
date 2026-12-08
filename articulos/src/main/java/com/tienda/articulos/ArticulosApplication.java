package com.tienda.articulos;

import jakarta.ws.rs.ApplicationPath;
import org.glassfish.jersey.jackson.JacksonFeature;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.spi.Container;
import org.glassfish.jersey.server.spi.ContainerLifecycleListener;

@ApplicationPath("/")
public class ArticulosApplication extends ResourceConfig {

    /** Constructor que usa Tomcat: la configuración sale del entorno. */
    public ArticulosApplication() {
        this(Config.fromEnv());
    }

    public ArticulosApplication(Config config) {
        Database db = new Database(config);
        register(JacksonFeature.withoutExceptionMappers());
        register(JsonConfig.class);
        register(ErroresMapper.class);
        register(new ArticulosResource(new ArticuloRepository(db), new UsuariosClient(config.usuariosUrl()),
                new ComprasClient(config.comprasUrl())));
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
