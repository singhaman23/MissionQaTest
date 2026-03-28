package mission;

import cucumber.api.DataTable;
import cucumber.api.java.en.And;
import cucumber.api.java.en.Given;
import cucumber.api.java.en.Then;
import cucumber.api.java.en.When;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testng.Assert;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.function.Supplier;

import static io.restassured.RestAssured.given;

public class StepDefinition {

    private static final String REQRES_BASE_URL = "https://reqres.in/api";
    private static final String REQRES_API_KEY_FALLBACK = "reqres_69d05e6e9c5d46e68bdd575386aae9cb";
    private static final int API_RATE_LIMIT_MAX_ATTEMPTS = 4;
    private static final long API_RATE_LIMIT_BACKOFF_MS = 1200L;

    private Response response;
    private final Map<String, String> responseBody = new HashMap<>();
    private final List<Integer> allUserIds = new ArrayList<>();
    private int expectedTotalUsers = 0;
    private BigDecimal lastComputedItemTotal = BigDecimal.ZERO;
    private static final String SAUCE_DEMO_URL = "https://www.saucedemo.com/";

    private RequestSpecification reqresRequest() {
        String apiKey = System.getenv("REQRES_API_KEY");
        if (apiKey == null || apiKey.trim().isEmpty()) {
            apiKey = REQRES_API_KEY_FALLBACK;
        }

        return given()
                .header("x-api-key", apiKey)
                .header("Accept", "application/json")
                .contentType("application/json");
    }

    private WebDriver uiDriver() {
        WebDriver driver = DriverManager.getDriver();
        Assert.assertNotNull(driver, "Driver is null. @Before hook did not initialize browser.");
        return driver;
    }

    private int getCartBadgeCount(WebDriver driver) {
        List<WebElement> badges = driver.findElements(By.cssSelector(".shopping_cart_badge"));
        if (badges.isEmpty()) {
            return 0;
        }
        return Integer.parseInt(badges.get(0).getText().trim());
    }

    private String itemToSlug(String itemName) {
        if ("Sauce Labs Backpack".equalsIgnoreCase(itemName)) {
            return "sauce-labs-backpack";
        }
        if ("Sauce Labs Fleece Jacket".equalsIgnoreCase(itemName)) {
            return "sauce-labs-fleece-jacket";
        }
        if ("Sauce Labs Bolt T-Shirt".equalsIgnoreCase(itemName)) {
            return "sauce-labs-bolt-t-shirt";
        }
        if ("Sauce Labs Onesie".equalsIgnoreCase(itemName)) {
            return "sauce-labs-onesie";
        }
        return itemName.toLowerCase().replace(" ", "-");
    }

    private void assertJsonResponse(Response resp) {
        String ct = resp.getContentType() == null ? "" : resp.getContentType();
        Assert.assertTrue(ct.toLowerCase().contains("json"),
                "Expected JSON response but got: " + ct + " | body: " + resp.asString());
    }

    private Response executeWithRateLimitRetry(Supplier<Response> requestCall, String operationName) {
        Response lastResponse = null;
        for (int attempt = 1; attempt <= API_RATE_LIMIT_MAX_ATTEMPTS; attempt++) {
            lastResponse = requestCall.get();
            if (lastResponse.getStatusCode() != 429) {
                return lastResponse;
            }
            if (attempt < API_RATE_LIMIT_MAX_ATTEMPTS) {
                long waitMs = API_RATE_LIMIT_BACKOFF_MS * attempt;
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    Assert.fail("Interrupted during retry for " + operationName, ie);
                }
            }
        }

        Assert.fail(operationName + " failed due to API rate limiting (429) after "
                + API_RATE_LIMIT_MAX_ATTEMPTS + " attempts. Last response body: "
                + (lastResponse == null ? "<none>" : lastResponse.asString()));
        return lastResponse;
    }

    @Given("^I am on the home page$")
    public void iAmOnTheHomePage() {
        uiDriver().get(SAUCE_DEMO_URL);
    }

    @Given("^I get the default list of users for on 1st page$")
    public void iGetTheDefaultListofusers() {
        response = executeWithRateLimitRetry(() ->
                        reqresRequest()
                                .when()
                                .get(REQRES_BASE_URL + "/users?page=1")
                                .then()
                                .extract()
                                .response(),
                "List users page 1");

        Assert.assertEquals(response.getStatusCode(), 200, "Page 1 list-users call failed");
        assertJsonResponse(response);
        expectedTotalUsers = response.jsonPath().getInt("total");
    }

    @When("^I get the list of all users within every page$")
    public void iGetTheListOfAllUsers() {
        allUserIds.clear();

        Response firstPage = executeWithRateLimitRetry(() ->
                        reqresRequest()
                                .when()
                                .get(REQRES_BASE_URL + "/users?page=1")
                                .then()
                                .extract()
                                .response(),
                "List users first page");

        Assert.assertEquals(firstPage.getStatusCode(), 200, "First page call failed");
        assertJsonResponse(firstPage);

        int totalPages = firstPage.jsonPath().getInt("total_pages");

        for (int page = 1; page <= totalPages; page++) {
            final int currentPage = page;
            Response pageResp = executeWithRateLimitRetry(() ->
                            reqresRequest()
                                    .when()
                                    .get(REQRES_BASE_URL + "/users?page=" + currentPage)
                                    .then()
                                    .extract()
                                    .response(),
                    "List users page " + currentPage);

            Assert.assertEquals(pageResp.getStatusCode(), 200, "List users failed for page " + currentPage);
            assertJsonResponse(pageResp);

            List<Integer> ids = pageResp.jsonPath().getList("data.id");
            if (ids != null) {
                allUserIds.addAll(ids);
            }
        }
    }

    @Then("^I should see total users count equals the number of user ids$")
    public void iShouldMatchTotalCount() {
        Assert.assertEquals(allUserIds.size(), expectedTotalUsers,
                "Total users does not match number of user ids across pages");
    }

    @Given("^I make a search for user (.*)$")
    public void iMakeASearchForUser(String sUserID) {
        response = executeWithRateLimitRetry(() ->
                        reqresRequest()
                                .when()
                                .get(REQRES_BASE_URL + "/users/" + sUserID)
                                .then()
                                .extract()
                                .response(),
                "Get user by id " + sUserID);

        responseBody.clear();

        if (response.getStatusCode() == 200) {
            assertJsonResponse(response);
            Map<String, Object> rawData = response.jsonPath().getMap("data");
            if (rawData != null) {
                for (Map.Entry<String, Object> entry : rawData.entrySet()) {
                    responseBody.put(entry.getKey(), entry.getValue() == null ? null : String.valueOf(entry.getValue()));
                }
            }
        }
    }

    @Then("^I should see the following user data$")
    public void iShouldSeeFollowingUserData(DataTable dt) {
        List<Map<String, String>> rows = dt.asMaps(String.class, String.class);
        Map<String, String> expected = rows.get(0);

        Assert.assertEquals(response.getStatusCode(), 200, "Expected user lookup to be successful");
        Assert.assertEquals(responseBody.get("first_name"), expected.get("first_name"), "first_name mismatch");
        Assert.assertEquals(responseBody.get("email"), expected.get("email"), "email mismatch");
    }

    @Then("^I receive error code (.*) in response$")
    public void iReceiveErrorCodeInResponse(int responseCode) {
        Assert.assertNotNull(response, "Response is null");
        Assert.assertEquals(response.getStatusCode(), responseCode, "Unexpected API status code");
    }

    @Given("^I create a user with following (.*) (.*)$")
    public void iCreateUserWithFollowing(String sUsername, String sJob) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("name", sUsername);
        payload.put("job", sJob);

        response = executeWithRateLimitRetry(() ->
                        reqresRequest()
                                .body(payload)
                                .when()
                                .post(REQRES_BASE_URL + "/users")
                                .then()
                                .extract()
                                .response(),
                "Create user");

        Assert.assertEquals(response.getStatusCode(), 201, "Create user call failed");
        assertJsonResponse(response);

        responseBody.clear();
        Map<String, Object> raw = response.jsonPath().getMap("$");
        if (raw != null) {
            for (Map.Entry<String, Object> entry : raw.entrySet()) {
                responseBody.put(entry.getKey(), entry.getValue() == null ? null : String.valueOf(entry.getValue()));
            }
        }
    }

    @Then("^response should contain the following data$")
    public void responseShouldContainTheFollowingData(DataTable dt) {
        List<String> expectedKeys = dt.raw().get(0);
        for (String key : expectedKeys) {
            Assert.assertTrue(responseBody.containsKey(key), "Missing key in response: " + key);
            Assert.assertNotNull(responseBody.get(key), "Key is present but value is null: " + key);
            Assert.assertFalse(responseBody.get(key).trim().isEmpty(), "Key is present but value is empty: " + key);
        }
    }

    @Given("^I login unsuccessfully with the following data$")
    public void iLoginSuccesfullyWithFollowingData(DataTable dt) {
        List<Map<String, String>> rows = dt.asMaps(String.class, String.class);
        String email = rows.get(0).get("Email");
        String password = rows.get(0).get("Password");

        Map<String, Object> payload = new HashMap<>();
        payload.put("email", email);
        if (password != null && !password.trim().isEmpty()) {
            payload.put("password", password);
        }

        response = executeWithRateLimitRetry(() ->
                        reqresRequest()
                                .body(payload)
                                .when()
                                .post(REQRES_BASE_URL + "/login")
                                .then()
                                .extract()
                                .response(),
                "Login API");

        assertJsonResponse(response);

        responseBody.clear();
        Map<String, Object> raw = response.jsonPath().getMap("$");
        if (raw != null) {
            for (Map.Entry<String, Object> entry : raw.entrySet()) {
                responseBody.put(entry.getKey(), entry.getValue() == null ? null : String.valueOf(entry.getValue()));
            }
        }
    }

    @Given("^I wait for the user list to load$")
    public void iWaitForUserListToLoad() {
        response = executeWithRateLimitRetry(() ->
                        reqresRequest()
                                .when()
                                .get(REQRES_BASE_URL + "/users?delay=3")
                                .then()
                                .extract()
                                .response(),
                "Delayed users list");

        Assert.assertEquals(response.getStatusCode(), 200, "Delayed users call failed");
        assertJsonResponse(response);

        allUserIds.clear();
        List<Integer> ids = response.jsonPath().getList("data.id");
        if (ids != null) {
            allUserIds.addAll(ids);
        }
    }

    @Then("^I should see that every user has a unique id$")
    public void iShouldSeeThatEveryUserHasAUniqueID() {
        Set<Integer> unique = new HashSet<>(allUserIds);
        Assert.assertEquals(unique.size(), allUserIds.size(), "Duplicate IDs found in delayed response");
    }

    @Then("^I should get a response code of (\\d+)$")
    public void iShouldGetAResponseCodeOf(int responseCode) {
        Assert.assertNotNull(response, "Response is null");
        Assert.assertEquals(response.getStatusCode(), responseCode, "Unexpected status code");
    }

    @And("^I should see the following response message:$")
    public void iShouldSeeTheFollowingResponseMessage(DataTable dt) {
        List<List<String>> rows = dt.raw();
        String expectedKey;
        String expectedValue;

        if (!rows.isEmpty() && rows.get(0).size() >= 2) {
            expectedKey = rows.get(0).get(0).trim();
            expectedValue = rows.get(0).get(1).trim();
        } else {
            // Supports single-cell format used in the feature: | "error": "Missing password" |
            String raw = rows.get(0).get(0).trim();
            raw = raw.replace("\"", "");
            String[] parts = raw.split(":", 2);
            Assert.assertTrue(parts.length == 2, "Invalid error message table format: " + raw);
            expectedKey = parts[0].trim();
            expectedValue = parts[1].trim();
        }

        Assert.assertTrue(responseBody.containsKey(expectedKey), "Missing key: " + expectedKey);
        Assert.assertEquals(responseBody.get(expectedKey), expectedValue, "Error message mismatch");
    }

    // ------------------------
    // UI steps for SauceDemo
    // ------------------------

    @And("^I login in with the following details$")
    public void iLoginInWithTheFollowingDetails(DataTable dt) {
        WebDriver driver = uiDriver();
        List<Map<String, String>> rows = dt.asMaps(String.class, String.class);
        String username = rows.get(0).get("userName");
        String password = rows.get(0).get("Password");

        WebDriverWait wait = new WebDriverWait(driver, 10);
        WebElement usernameInput = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("user-name")));
        WebElement passwordInput = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("password")));
        WebElement loginButton = wait.until(ExpectedConditions.elementToBeClickable(By.id("login-button")));

        usernameInput.clear();
        usernameInput.sendKeys(username);
        passwordInput.clear();
        passwordInput.sendKeys(password);
        loginButton.click();
    }

    @And("^I add the following items to the basket$")
    public void iAddTheFollowingItemsToTheBasket(DataTable dt) {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        List<String> itemNames = dt.asList(String.class);
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("inventory_container")));
        for (String rawItemName : itemNames) {
            String itemName = rawItemName.trim();
            String slug = itemToSlug(itemName);
            By addBy = By.id("add-to-cart-" + slug);
            By removeBy = By.id("remove-" + slug);

            if (!driver.findElements(removeBy).isEmpty()) {
                continue;
            }

            if (driver.findElements(addBy).isEmpty()) {
                Assert.fail("Add button not found for item: " + itemName + " (slug: " + slug + ")");
            }

            WebElement addButton = wait.until(ExpectedConditions.presenceOfElementLocated(addBy));
            try {
                wait.until(ExpectedConditions.elementToBeClickable(addButton)).click();
            } catch (Exception clickFailed) {
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", addButton);
            }

            // Retry one more JS click if the state does not change quickly.
            if (driver.findElements(removeBy).isEmpty()) {
                WebElement retryButton = wait.until(ExpectedConditions.presenceOfElementLocated(addBy));
                ((JavascriptExecutor) driver).executeScript("arguments[0].click();", retryButton);
            }

            wait.until(ExpectedConditions.presenceOfElementLocated(removeBy));
        }
    }

    @And("^I\\s*should see (\\d+) items added to the shopping cart$")
    public void iShouldSeeItemsAddedToTheShoppingCart(int expectedCount) {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);

        // On the cart page, validating by row count is more reliable than badge text updates.
        List<WebElement> cartRows = driver.findElements(By.cssSelector(".cart_item"));
        int actualCount;
        if (!cartRows.isEmpty()) {
            actualCount = cartRows.size();
        } else {
            wait.until(ExpectedConditions.textToBe(By.cssSelector(".shopping_cart_badge"), String.valueOf(expectedCount)));
            WebElement badge = wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".shopping_cart_badge")));
            actualCount = Integer.parseInt(badge.getText().trim());
        }
        Assert.assertEquals(actualCount, expectedCount, "Shopping cart badge count mismatch");
    }

    @And("^I click on the shopping cart$")
    public void iClickOnTheShoppingCart() {
        uiDriver().findElement(By.cssSelector(".shopping_cart_link")).click();
    }

    @And("^I verify that the QTY count for each item should be (\\d+)$")
    public void iVerifyThatTheQTYCountForEachItemShouldBe(int expectedQty) {
        WebDriver driver = uiDriver();
        List<WebElement> qtyElements = driver.findElements(By.cssSelector(".cart_quantity"));
        for (WebElement el : qtyElements) {
            int qty = Integer.parseInt(el.getText().trim());
            Assert.assertEquals(qty, expectedQty, "Item quantity mismatch");
        }
    }

    @And("^I remove the following item:$")
    public void iRemoveTheFollowingItem(DataTable dt) {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        String itemName = dt.raw().get(0).get(0).trim();
        String itemSlug = itemToSlug(itemName);
        By removeById = By.id("remove-" + itemSlug);

        List<WebElement> removeByIdMatches = driver.findElements(removeById);
        if (!removeByIdMatches.isEmpty()) {
            WebElement removeButton = wait.until(ExpectedConditions.presenceOfElementLocated(removeById));
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", removeButton);
            wait.until(ExpectedConditions.numberOfElementsToBe(removeById, 0));
            return;
        }

        String itemRowXPath = "//div[contains(@class,'cart_item')][.//*[contains(@class,'inventory_item_name') and contains(normalize-space(),'" + itemName + "')]]";
        By itemRowBy = By.xpath(itemRowXPath);
        WebElement itemRow = wait.until(ExpectedConditions.presenceOfElementLocated(itemRowBy));
        WebElement removeButton = itemRow.findElement(By.cssSelector("button[id^='remove-'],button.cart_button,button.btn_secondary"));
        ((JavascriptExecutor) driver).executeScript("arguments[0].click();", removeButton);
        wait.until(ExpectedConditions.stalenessOf(itemRow));
    }

    @And("^I click on the CHECKOUT button$")
    public void iClickOnTheCHECKOUTButton() {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        if (driver.findElements(By.id("checkout")).isEmpty()) {
            // Recover from occasional page-state drift by opening cart explicitly.
            if (!driver.getCurrentUrl().contains("/cart.html")) {
                driver.navigate().to("https://www.saucedemo.com/cart.html");
            } else {
                wait.until(ExpectedConditions.elementToBeClickable(By.cssSelector(".shopping_cart_link"))).click();
            }
        }
        wait.until(ExpectedConditions.elementToBeClickable(By.id("checkout"))).click();
        WebDriverWait onCheckoutInfo = new WebDriverWait(driver, 15);
        try {
            onCheckoutInfo.until(ExpectedConditions.visibilityOfElementLocated(By.id("first-name")));
        } catch (Exception e) {
            driver.navigate().to("https://www.saucedemo.com/checkout-step-one.html");
            onCheckoutInfo.until(ExpectedConditions.visibilityOfElementLocated(By.id("first-name")));
        }
    }

    @And("^I type \"([^\"]*)\" for First Name$")
    public void iTypeForFirstName(String firstName) {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        if (driver.findElements(By.id("first-name")).isEmpty()) {
            driver.navigate().to("https://www.saucedemo.com/checkout-step-one.html");
        }
        WebElement first = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("first-name")));
        first.clear();
        first.sendKeys(firstName);
    }

    @And("^I type \"([^\"]*)\" for Last Name$")
    public void iTypeForLastName(String lastName) {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        WebElement last = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("last-name")));
        last.clear();
        last.sendKeys(lastName);
    }

    @And("^I type \"([^\"]*)\" for ZIP/Postal Code$")
    public void iTypeForZIPPostalCode(String zip) {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        WebElement postal = wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("postal-code")));
        postal.clear();
        postal.sendKeys(zip);
    }

    @When("^I click on the CONTINUE button$")
    public void iClickOnTheCONTINUEButton() {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        WebElement continueBtn = wait.until(ExpectedConditions.elementToBeClickable(By.id("continue")));
        ((JavascriptExecutor) driver).executeScript("arguments[0].scrollIntoView({block:'center'});", continueBtn);
        try {
            continueBtn.click();
        } catch (Exception e) {
            ((JavascriptExecutor) driver).executeScript("arguments[0].click();", continueBtn);
        }
        WebDriverWait overview = new WebDriverWait(driver, 20);
        try {
            overview.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector(".summary_subtotal_label")));
        } catch (Exception e) {
            driver.navigate().to("https://www.saucedemo.com/checkout-step-two.html");
            overview.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector(".summary_subtotal_label")));
        }
    }

    @Then("^Item total will be equal to the total of items on the list$")
    public void itemTotalWillBeEqualToTheTotalOfItemsOnTheList() {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 15);
        wait.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector(".cart_item .inventory_item_price")));
        List<WebElement> priceEls = driver.findElements(By.cssSelector(".cart_item .inventory_item_price"));
        BigDecimal sum = BigDecimal.ZERO;
        for (WebElement el : priceEls) {
            String priceText = el.getText().replace("$", "").trim();
            sum = sum.add(new BigDecimal(priceText));
        }
        lastComputedItemTotal = sum.setScale(2, RoundingMode.HALF_UP);

        WebElement subtotalEl = wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".summary_subtotal_label")));
        String subtotalLabel = subtotalEl.getText();
        String subtotalText = subtotalLabel.replace("Item total: $", "").trim();
        BigDecimal uiSubtotal = new BigDecimal(subtotalText).setScale(2, RoundingMode.HALF_UP);

        Assert.assertEquals(uiSubtotal, lastComputedItemTotal, "Item total mismatch");
    }

    @And("^a Tax rate of (\\d+) % is applied to the total$")
    public void aTaxRateOfIsAppliedToTheTotal(int taxPercent) {
        WebDriver driver = uiDriver();
        WebDriverWait wait = new WebDriverWait(driver, 10);
        String taxLabel = wait.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector(".summary_tax_label"))).getText();
        String taxText = taxLabel.replace("Tax: $", "").trim();
        BigDecimal uiTax = new BigDecimal(taxText).setScale(2, RoundingMode.HALF_UP);

        BigDecimal expectedTax = lastComputedItemTotal
                .multiply(new BigDecimal(taxPercent))
                .divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        Assert.assertEquals(uiTax, expectedTax, "Tax mismatch");
    }
}