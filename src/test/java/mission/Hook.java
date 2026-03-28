package mission;

import cucumber.api.Scenario;
import cucumber.api.java.After;
import cucumber.api.java.Before;
import io.github.bonigarcia.wdm.WebDriverManager;
import org.apache.commons.io.FileUtils;
import org.openqa.selenium.*;
import org.openqa.selenium.chrome.ChromeDriver;

import java.io.File;
import java.io.IOException;
import java.sql.Timestamp;
import java.util.Date;
import java.util.concurrent.TimeUnit;

public class Hook {

    private static final int WAIT_SEC = 20;

    @Before
    public void initializeTest() {
        WebDriverManager.chromedriver().setup();
        WebDriver driver = new ChromeDriver();

        driver.manage().deleteAllCookies();
        driver.manage().timeouts().pageLoadTimeout(WAIT_SEC, TimeUnit.SECONDS);
        driver.manage().timeouts().implicitlyWait(WAIT_SEC, TimeUnit.SECONDS);
        driver.manage().timeouts().setScriptTimeout(WAIT_SEC, TimeUnit.SECONDS);

        DriverManager.setDriver(driver);
    }

    @After
    public void tearDown(Scenario scenario) {
        WebDriver driver = DriverManager.getDriver();
        try {
            if (driver != null && scenario.isFailed()) {
                try {
                    driver.getTitle();

                    String screenShotFilename = scenario.getName().replace(" ", "")
                            + new Timestamp(new Date().getTime()).toString().replaceAll("[^a-zA-Z0-9]", "")
                            + "_Chrome.jpg";

                    File scrFile = ((TakesScreenshot) driver).getScreenshotAs(OutputType.FILE);
                    FileUtils.copyFile(scrFile, new File("./Screenshots/" + screenShotFilename));
                } catch (NoSuchWindowException | NoSuchSessionException ignored) {
                } catch (IOException ignored) {
                } catch (Exception ignored) {
                }
            }
        } finally {
            if (driver != null) {
                try {
                    driver.quit();
                } catch (Exception ignored) {
                }
            }
            DriverManager.unload();
        }
    }
}