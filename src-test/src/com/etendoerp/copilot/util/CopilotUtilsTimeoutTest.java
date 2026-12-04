/*
 *************************************************************************
 * The contents of this file are subject to the Etendo License
 * (the "License"), you may not use this file except in compliance with
 * the License.
 * You may obtain a copy of the License at
 * https://github.com/etendosoftware/etendo_core/blob/main/legal/Etendo_license.txt
 * Software distributed under the License is distributed on an
 * "AS IS" basis, WITHOUT WARRANTY OF ANY KIND, either express or
 * implied. See the License for the specific language governing rights
 * and limitations under the License.
 * All portions are Copyright © 2021–2025 FUTIT SERVICES, S.L
 * All Rights Reserved.
 * Contributor(s): Futit Services S.L.
 *************************************************************************
 */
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
  private final CountDownLatch stopped = new CountDownLatch(1);

  /** Starts the stub; it sleeps {@code delayMs} before sending the headers. */
  @Before
  public void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext("/executeTool", exchange -> {
      try {
        stopped.await(delayMs, TimeUnit.MILLISECONDS);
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
    stopped.countDown();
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
