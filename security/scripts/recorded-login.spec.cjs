const { chromium } = require("playwright");

async function runRecordedLogin(page, options = {}) {
  const loginUrl = options.loginUrl || "http://localhost:5173/login";
  const username = options.username || process.env.PW_USERNAME || "";
  const password = options.password || process.env.PW_PASSWORD || "";

  await page.goto(loginUrl);
  await page.getByRole("button", { name: "Sign in with Cognito" }).click();

  if (!username || !password) {
    return;
  }

  await page.getByRole("textbox", { name: "name@host.com" }).click();
  await page.getByRole("textbox", { name: "name@host.com" }).fill(username);
  await page.getByRole("textbox", { name: "Password" }).click();
  await page.getByRole("textbox", { name: "Password" }).fill(password);
  await page.getByRole("button", { name: "submit" }).click();
}

module.exports = {
  runRecordedLogin,
};

if (require.main === module) {
  (async () => {
    const browser = await chromium.launch({ headless: false });
    const context = await browser.newContext();
    const page = await context.newPage();
    try {
      await runRecordedLogin(page, {
        loginUrl: process.env.PW_LOGIN_URL || "http://localhost:5173/login",
      });
    } finally {
      await context.close();
      await browser.close();
    }
  })();
}
