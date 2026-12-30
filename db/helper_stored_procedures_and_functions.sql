use portfolio_manager;


DROP PROCEDURE IF EXISTS run_strategy_date;
DELIMITER //
CREATE PROCEDURE run_strategy_date(
	strat_id INT,
    date_in DATE,
    amount DECIMAL(18,6),
    comm DECIMAL(18,6),
    pidin INT
) 
BEGIN
	DECLARE done INT DEFAULT 0;
	DECLARE stock VARCHAR(20);
    DECLARE weight DECIMAL(9,6);
    DECLARE price DECIMAL(18,6);
    DECLARE ind_amount DECIMAL(24,10);
    DECLARE temp_d DATE;
    DECLARE stock_count DECIMAL(24,10);
    DECLARE msg VARCHAR(128);
    
	DECLARE cur CURSOR FOR 
		SELECT stock_ticker, weightage
        FROM strategy_element
        WHERE sid = strat_id;
    
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;
    
    OPEN cur;
    
    getStratElements : LOOP
        FETCH cur into stock, weight;
        
		IF done = 1 
			THEN LEAVE getStratElements;
		END IF;
        
        SET ind_amount = (weight / 100) * amount - comm;
        
        IF NOT EXISTS (SELECT 1 FROM stock_data WHERE stock_ticker = stock) THEN
			SET msg = CONCAT("No price data for ", stock, ". Please try again!");
			SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = msg;
        END IF;
        
        -- roll forward to the next close; with none published yet there is nothing to buy
        SELECT MIN(date) INTO temp_d
        FROM stock_data
        WHERE stock_ticker = stock AND date >= date_in;
        
        IF temp_d IS NOT NULL THEN
			SELECT close INTO price
			FROM stock_data
			WHERE stock_ticker = stock and date = temp_d;
            
			SET stock_count = ind_amount / price;
            
			call insert_new_transaction(stock, pidin, "BUY", stock_count, price, temp_d, comm);
        END IF;

    END LOOP getStratElements;
END //
DELIMITER ;



-- RUN STRATEGY
DROP PROCEDURE IF EXISTS run_strategy;
DELIMITER //
CREATE PROCEDURE run_strategy(
	strat_id INT
)
BEGIN
	DECLARE start_d DATE;
	DECLARE end_d DATE;
    DECLARE temp_d DATE;
    DECLARE freq INT;
	DECLARE amountin DECIMAL(18,6);
    DECLARE comm DECIMAL(18,6);
    DECLARE pidin INT;
    
    SELECT start_date, end_date, frequency, amount, commission, pid
    INTO start_d, end_d, freq, amountin, comm, pidin
    FROM strategy
    WHERE sid = strat_id;
    
    SET temp_d = start_d;
    
    WHILE start_d <= LEAST(end_d, CURDATE()) DO
		call run_strategy_date(strat_id, temp_d, amountin, comm, pidin);
        
        SET start_d = DATE_ADD(start_d, INTERVAL freq day);
        SET temp_d = start_d;
    END WHILE;
    
END//
DELIMITER ;



-- delete portfolio 
DROP PROCEDURE IF EXISTS delete_portfolio;
DELIMITER //
CREATE PROCEDURE delete_portfolio(
	userid INT, 
    portfolioname VARCHAR(20)
)
BEGIN
	DECLARE pid_in INT;
    
    SELECT pid into pid_in
    FROM portfolio
    WHERE user_id = userid AND pname = portfolioname;
    
    DELETE FROM portfolio
    WHERE pid = pid_in;
END //
DELIMITER ;



-- update_profile
DROP PROCEDURE IF EXISTS update_profile_details;
DELIMITER //
CREATE PROCEDURE update_profile_details(
	userid INT,
    nick_namein VARCHAR(20), 
    phone_numberin VARCHAR(10),
    passwordin varchar(256)
)
BEGIN
	UPDATE user
    SET nick_name = nick_namein, phone_number = phone_numberin, password = COALESCE(passwordin, password)
    where id = userid;
END //
DELIMITER ;