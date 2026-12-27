// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import java.io.IOException;
import java.net.URL;
import javax.imageio.ImageIO;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Shows that {@link ModuleRulesTest#ONLY_WIFI_USES_THE_NETWORK} sees the ways into the network that need no socket.
 */
class NetworkRuleTest {
    @ParameterizedTest
    @ValueSource(classes = {Content.class, TypedContent.class, Reference.class, Picture.class, Naming.class})
    void theRuleSeesEveryWayOut(Class<?> offender) {
        assertThat(ModuleRulesTest.ONLY_WIFI_USES_THE_NETWORK
                .evaluate(new ClassFileImporter().importClasses(offender))
                .hasViolation()).isTrue();
    }

    static final class Content {
        Object read(URL url) throws IOException {
            return url.getContent();
        }
    }

    static final class TypedContent {
        Object read(URL url) throws IOException {
            return url.getContent(new Class<?>[] {String.class});
        }
    }

    static final class Reference {
        interface Way {
            Object open(URL url) throws IOException;
        }

        Way way() {
            return URL::openStream;
        }
    }

    static final class Picture {
        Object read(URL url) throws IOException {
            return ImageIO.read(url);
        }
    }

    static final class Naming {
        Object look() throws NamingException {
            return new InitialContext().lookup("ldap://example");
        }
    }
}
