package com.etendoerp.copilot.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Properties;

import org.codehaus.jettison.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openbravo.base.exception.OBException;

import com.sun.net.httpserver.HttpServer;

/**
 * Tests the optional timeout of {@link CopilotUtils#getResponseFromCopilot} against a local HTTP
 * server that stands for the Copilot service.
 */
public class CopilotUtilsTimeoutTest {

  private HttpServer server;
  private Properties properties;
  private volatile long delayMs;

  /** Starts the stub; it sleeps {@code delayMs} before sending the headers. */
  @Before
  public void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext("/executeTool", exchange -> {
      try {
        Thread.sleep(delayMs);
        byte[] body = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        exchange.getResponseBody().write(body);
      } catch (InterruptedException | IOException e) {
        // the client gave up
      } finally {
        exchange.close();
      }
    });
    server.start();
    properties = new Properties();
    properties.setProperty("copilot.host", "localhost");
    properties.setProperty("copilot.port", String.valueOf(server.getAddress().getPort()));
  }

  /** Stops the stub. */
  @After
  public void tearDown() {
    server.stop(0);
  }

  /** A slow answer ends in an OBException caused by an HttpTimeoutException, soon. */
  @Test
  public void aSlowCopilotAnswerTimesOut() {
    delayMs = 2000;
    long start = System.currentTimeMillis();
    try {
      CopilotUtils.getResponseFromCopilot(properties, "executeTool", new JSONObject(), null,
          Duration.ofMillis(200));
      fail("expected a timeout");
    } catch (OBException e) {
      assertTrue(e.getCause() instanceof HttpTimeoutException);
    }
    assertTrue(System.currentTimeMillis() - start < 1500);
  }

  /** An answer inside the limit is returned. */
  @Test
  public void aFastAnswerWithinTheTimeoutIsReturned() {
    delayMs = 0;
    HttpResponse<String> response = CopilotUtils.getResponseFromCopilot(properties, "executeTool",
        new JSONObject(), null, Duration.ofSeconds(5));
    assertEquals(200, response.statusCode());
    assertEquals("{\"ok\":true}", response.body());
  }

  /** The four-argument call keeps waiting without a limit. */
  @Test
  public void theFourArgumentCallHasNoTimeout() {
    delayMs = 500;
    HttpResponse<String> response = CopilotUtils.getResponseFromCopilot(properties, "executeTool",
        new JSONObject(), null);
    assertEquals(200, response.statusCode());
  }
}
