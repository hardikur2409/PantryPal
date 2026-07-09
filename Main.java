package com.pantrypal;

import com.pantrypal.model.Product;
import com.pantrypal.service.PantryService;
import com.pantrypal.service.ProductLookupService;
import com.pantrypal.web.DashboardServer;

/**
 * Entry point: wires up the services and starts the dashboard on
 * http://localhost:8080/. Seeds a few demo items so the dashboard isn't
 * empty on first run -- handy for the contest demo video.
 */
public class Main {

    public static void main(String[] args) throws Exception {
        PantryService pantryService = new PantryService();
        ProductLookupService lookupService = new ProductLookupService();

        seedDemoData(pantryService, lookupService);

        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        DashboardServer server = new DashboardServer(pantryService, lookupService, port);
        server.start();

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
    }

    private static void seedDemoData(PantryService pantryService, ProductLookupService lookupService) {
        Product milk = lookupService.manualEntry("0001", "Susu UHT", "Dairy", 7);
        Product bread = lookupService.manualEntry("0002", "Roti Tawar", "Bakery", 4);
        Product cannedBeans = lookupService.manualEntry("0003", "Kacang Kaleng", "Canned", 365);

        pantryService.addItem(milk, 2);
        pantryService.addItem(bread, 1);
        pantryService.addItem(cannedBeans, 5);
    }
}
