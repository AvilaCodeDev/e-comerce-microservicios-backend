package com.tienda.usuarios;

import jakarta.ws.rs.ApplicationPath;
import org.glassfish.jersey.jackson.JacksonFeature;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.server.spi.Container;
import org.glassfish.jersey.server.spi.ContainerLifecycleListener;

@ApplicationPath("/")
public class UsuariosApplication extends ResourceConfig {

    /** Constructor que usa Tomcat: la configuración sale del entorno. */
    public UsuariosApplication() {
        this(Config.fromEnv());
    }

    public UsuariosApplication(Config config) {
        Database db = new Database(config);
        register(JacksonFeature.withoutExceptionMappers());
        register(JsonConfig.class);
        register(ErroresMapper.class);
        register(new UsuariosResource(new UsuarioRepository(db), new ComprasClient(config.comprasUrl())));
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
