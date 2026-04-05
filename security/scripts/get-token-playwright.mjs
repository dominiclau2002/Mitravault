#!/usr/bin/env node

import path from "node:path";
import { createRequire } from "node:module";
import { fileURLToPath } from "node:url";

const args = process.argv.slice(2);
const require = createRequire(import.meta.url);
const scriptDir = path.dirname(fileURLToPath(import.meta.url));

const options = {
  loginUrl: "http://localhost:5173/login",
  storageKey: "crm_auth",
  fallbackStorageKey: "crm_token",
  timeoutMs: 180000,
  pollIntervalMs: 500,
  headed: false,
  useRecordedFlow: true,
  recordedFlowPath: path.join(scriptDir, "recorded-login.spec.cjs"),
  loginButtonSelector: 'button[aria-label="Sign in with Cognito"]',
  username: "",
  password: "",
};

for (let i = 0; i < args.length; i += 1) {
  const arg = args[i];
  const next = args[i + 1];
  if (arg === "--login-url" && next) {
    options.loginUrl = next;
    i += 1;
  } else if (arg === "--storage-key" && next) {
    options.storageKey = next;
    i += 1;
  } else if (arg === "--fallback-storage-key" && next) {
    options.fallbackStorageKey = next;
    i += 1;
  } else if (arg === "--timeout-ms" && next) {
    options.timeoutMs = Number(next);
    i += 1;
  } else if (arg === "--poll-interval-ms" && next) {
    options.pollIntervalMs = Number(next);
    i += 1;
  } else if (arg === "--headed") {
    options.headed = true;
  } else if (arg === "--username" && next) {
    options.username = next;
    i += 1;
  } else if (arg === "--password" && next) {
    options.password = next;
    i += 1;
  } else if (arg === "--recorded-flow" && next) {
    options.recordedFlowPath = next;
    i += 1;
  } else if (arg === "--no-recorded-flow") {
    options.useRecordedFlow = false;
  }
}

const delay = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function maybeFillHostedUi(page, username, password) {
  if (!username || !password) {
    return;
  }

  const usernameSelectors = ['input[name="username"]', '#username', 'input[type="email"]'];
  const passwordSelectors = ['input[name="password"]', '#password', 'input[type="password"]'];

  let usernameLocator = null;
  for (const selector of usernameSelectors) {
    const loc = page.locator(selector).first();
    if ((await loc.count()) > 0) {
      usernameLocator = loc;
      break;
    }
  }

  let passwordLocator = null;
  for (const selector of passwordSelectors) {
    const loc = page.locator(selector).first();
    if ((await loc.count()) > 0) {
      passwordLocator = loc;
      break;
    }
  }

  if (!usernameLocator || !passwordLocator) {
    return;
  }

  await usernameLocator.fill(username);
  await passwordLocator.fill(password);

  const submitCandidates = [
    'button[type="submit"]',
    'input[type="submit"]',
    'button:has-text("Sign in")',
    'button:has-text("Log in")',
  ];

  for (const selector of submitCandidates) {
    const loc = page.locator(selector).first();
    if ((await loc.count()) > 0) {
      await loc.click();
      return;
    }
  }
}

async function waitForToken(page, optionsIn) {
  const startedAt = Date.now();
  while (Date.now() - startedAt < optionsIn.timeoutMs) {
    try {
      const tokenData = await page.evaluate(({ storageKey, fallbackStorageKey }) => {
        const rawAuth = localStorage.getItem(storageKey);
        if (rawAuth) {
          try {
            const parsed = JSON.parse(rawAuth);
            if (parsed?.token) {
              return {
                token: parsed.token,
                user: parsed.user || null,
                storageKey,
              };
            }
          } catch {
            return null;
          }
        }

        const fallback = localStorage.getItem(fallbackStorageKey);
        if (fallback) {
          return {
            token: fallback,
            user: null,
            storageKey: fallbackStorageKey,
          };
        }

        return null;
      }, {
        storageKey: optionsIn.storageKey,
        fallbackStorageKey: optionsIn.fallbackStorageKey,
      });

      if (tokenData?.token) {
        return tokenData;
      }
    } catch {
      // Ignore cross-origin and transient navigation errors while redirecting.
    }

    await delay(optionsIn.pollIntervalMs);
  }

  throw new Error(`Token was not found in localStorage within ${optionsIn.timeoutMs}ms.`);
}

async function main() {
  let playwright;
  try {
    playwright = await import("playwright");
  } catch {
    throw new Error("Playwright is not installed. Run `Push-Location security; npm install; npx playwright install chromium; Pop-Location`.");
  }

  const browser = await playwright.chromium.launch({ headless: !options.headed });
  try {
    const context = await browser.newContext();
    const page = await context.newPage();

    if (options.useRecordedFlow) {
      const flowPath = path.isAbsolute(options.recordedFlowPath)
        ? options.recordedFlowPath
        : path.resolve(process.cwd(), options.recordedFlowPath);
      const flowModule = require(flowPath);
      if (!flowModule || typeof flowModule.runRecordedLogin !== "function") {
        throw new Error(`Recorded flow at '${flowPath}' must export runRecordedLogin(page, options).`);
      }
      await flowModule.runRecordedLogin(page, {
        loginUrl: options.loginUrl,
        username: options.username,
        password: options.password,
      });
    } else {
      await page.goto(options.loginUrl, { waitUntil: "domcontentloaded" });
      const loginButton = page.locator(options.loginButtonSelector).first();
      if ((await loginButton.count()) > 0) {
        await loginButton.click();
      }
      await maybeFillHostedUi(page, options.username, options.password);
    }

    const tokenData = await waitForToken(page, options);

    const result = {
      token: tokenData.token,
      user: tokenData.user,
      storageKey: tokenData.storageKey,
      currentUrl: page.url(),
      capturedAtUtc: new Date().toISOString(),
    };

    process.stdout.write(`${JSON.stringify(result)}\n`);
  } finally {
    await browser.close();
  }
}

main().catch((err) => {
  process.stderr.write(`${err.message}\n`);
  process.exit(1);
});
