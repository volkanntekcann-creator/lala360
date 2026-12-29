import test from "node:test";
import assert from "node:assert/strict";
import worker from "../src/index.js";

const token = "test-only-secret";
const weatherRequest = (body, headers = {}) => new Request("https://lala360.test/weather", {
  method: "POST",
  headers: {
    Authorization: `Bearer ${token}`,
    "Content-Type": "application/json",
    ...headers
  },
  body: JSON.stringify(body)
});
const env = { LALA_CLIENT_TOKEN: token };
const sampleWeather = {
  resolvedAddress: "Eskişehir, Türkiye",
  currentConditions: {
    datetime: "20:00:00",
    temp: 2.4,
    feelslike: -0.3,
    humidity: 71,
    precip: 0,
    precipprob: 10,
    windspeed: 8.2,
    conditions: "Parçalı bulutlu"
  }
};

test("weather route requires the legacy client token", async () => {
  const response = await worker.fetch(new Request("https://lala360.test/weather", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ city: "Eskişehir" })
  }), env);
  assert.equal(response.status, 401);
});

test("weather route rejects invalid coordinates without calling provider", async () => {
  const originalFetch = globalThis.fetch;
  let called = false;
  globalThis.fetch = async () => { called = true; throw new Error("unexpected fetch"); };
  try {
    const response = await worker.fetch(weatherRequest({ latitude: 91, longitude: 0 }), env);
    assert.equal(response.status, 400);
    assert.equal(called, false);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("weather route returns real provider fields and attribution for a city", async () => {
  const originalFetch = globalThis.fetch;
  let requestedUrl = "";
  let cacheOptions;
  globalThis.fetch = async (url, options) => {
    requestedUrl = String(url);
    cacheOptions = options?.cf;
    return new Response(JSON.stringify(sampleWeather), {
      status: 200,
      headers: { "Content-Type": "application/json" }
    });
  };
  try {
    const response = await worker.fetch(weatherRequest({ city: "Eskişehir" }), env);
    const body = await response.json();
    assert.equal(response.status, 200);
    assert.equal(body.memory_source, "none");
    assert.equal(body.weather_source, "visual-crossing");
    assert.match(body.reply, /Eskişehir, Türkiye/);
    assert.match(body.reply, /2,4 °C/);
    assert.match(body.reply, /Anlık yağış ölçümü: 0 mm/);
    assert.match(body.reply, /Yağış olasılığı: %10/);
    assert.match(body.reply, /Visual Crossing/);
    assert.match(requestedUrl, /Eski%C5%9Fehir/);
    assert.doesNotMatch(requestedUrl, /key=/i);
    assert.match(requestedUrl, /lang=tr/);
    assert.match(requestedUrl, /appid=lala360/);
    assert.equal(cacheOptions.cacheTtl, 600);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("weather route rounds device coordinates before sending them upstream", async () => {
  const originalFetch = globalThis.fetch;
  let requestedUrl = "";
  globalThis.fetch = async (url) => {
    requestedUrl = String(url);
    return new Response(JSON.stringify(sampleWeather), { status: 200 });
  };
  try {
    const response = await worker.fetch(weatherRequest({
      latitude: 39.7767,
      longitude: 30.5206
    }), env);
    assert.equal(response.status, 200);
    assert.match(requestedUrl, /39\.78%2C30\.52/);
    assert.doesNotMatch(requestedUrl, /39\.7767|30\.5206/);
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("weather route never formats missing temperature as a placeholder", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response(JSON.stringify({
    resolvedAddress: "Eskişehir, Türkiye",
    currentConditions: { conditions: "Cloudy" }
  }), { status: 200 });
  try {
    const response = await worker.fetch(weatherRequest({ city: "Eskişehir" }), env);
    assert.equal(response.status, 502);
    assert.equal((await response.json()).error, "Weather data is incomplete");
  } finally {
    globalThis.fetch = originalFetch;
  }
});

test("weather provider rate limits become a controlled service-unavailable response", async () => {
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response("rate limited", { status: 429 });
  try {
    const response = await worker.fetch(weatherRequest({ city: "Eskişehir" }), env);
    assert.equal(response.status, 503);
    assert.equal((await response.json()).error, "Weather provider rate limit reached");
  } finally {
    globalThis.fetch = originalFetch;
  }
});
