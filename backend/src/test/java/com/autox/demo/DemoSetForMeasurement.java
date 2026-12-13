package com.autox.demo;

import com.autox.catalog.VehicleMake;
import com.autox.catalog.VehicleMakeRepository;
import com.autox.catalog.VehicleModel;
import com.autox.catalog.VehicleModelRepository;
import com.autox.listing.ListingService;
import com.autox.listing.OfferType;
import com.autox.listing.dto.CreateListingRequest;
import com.autox.listing.dto.DamageDeclaration;
import com.autox.listing.dto.LeasingDeclaration;
import com.autox.reference.Country;
import com.autox.reference.CountryRepository;
import com.autox.user.AppUser;
import com.autox.user.AppUserRepository;
import com.autox.user.ProProfile;
import com.autox.user.ProProfileRepository;
import com.autox.user.UserRole;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The demo set, published as the seed publishes it, without the photos: the same cars, sellers,
 * descriptions and requests ({@link DemoData#request}), each with a photo row in place of an
 * upload. The full seed uploads three real photos per listing, a minute for every forty listings;
 * detection reads none of them.
 *
 * <p>Every listing the seed makes: the {@value DemoCatalogue#SIZE} of the catalogue, the market
 * sample, the new cars, the damaged ones and the leasing offers. All are legitimate, so every one
 * that detection flags is a false positive.
 *
 * <p>Two things differ from a seeded database, both because the seed runs in minutes what real
 * sellers did over months: the accounts are dated a year back, and each listing's publication is
 * dated as the seed dates it ({@code publishedDaysAgo}). Without that, S5 would read every demo
 * seller as a new account publishing dozens of listings in a day.
 */
@Component
public class DemoSetForMeasurement {

    /** One listing of the set, which part of the set it belongs to, and what it was created from. */
    public record Seeded(UUID listingId, String part, String title, CreateListingRequest request) {
    }

    private final ListingService listings;
    private final AppUserRepository users;
    private final ProProfileRepository proProfiles;
    private final CountryRepository countries;
    private final VehicleMakeRepository makes;
    private final VehicleModelRepository models;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public DemoSetForMeasurement(ListingService listings, AppUserRepository users, ProProfileRepository proProfiles,
                                 CountryRepository countries, VehicleMakeRepository makes,
                                 VehicleModelRepository models, JdbcTemplate jdbc,
                                 PlatformTransactionManager transactionManager) {
        this.listings = listings;
        this.users = users;
        this.proProfiles = proProfiles;
        this.countries = countries;
        this.makes = makes;
        this.models = models;
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /** Publishes the whole set and answers its listings. */
    public List<Seeded> seed() {
        Map<String, UUID> sellers = sellers();
        Map<String, UUID[]> catalogue = catalogue();
        List<Seeded> seeded = new ArrayList<>();
        for (DemoCatalogue.Vehicle vehicle : DemoCatalogue.vehicles()) {
            seeded.add(publish("catalogue", vehicle, sellers, catalogue, DemoDetails.description(vehicle), null, null));
        }
        for (DemoCatalogue.Vehicle vehicle : DemoCatalogue.MARKET_SAMPLE) {
            seeded.add(publish("market", vehicle, sellers, catalogue, DemoDetails.description(vehicle), null, null));
        }
        for (DemoCatalogue.NewVehicle car : DemoCatalogue.NEW_CARS) {
            seeded.add(publish("new", car.vehicle(), sellers, catalogue, DemoDetails.newDescription(car), null, null));
        }
        for (DemoCatalogue.DamagedVehicle damaged : DemoCatalogue.DAMAGED) {
            seeded.add(publish("damaged", damaged.vehicle(), sellers, catalogue, DemoDetails.damagedDescription(damaged),
                    new DamageDeclaration(true, damaged.types(), damaged.running(), damaged.description()), null));
        }
        for (DemoCatalogue.LeasedVehicle leased : DemoCatalogue.LEASED) {
            seeded.add(publish("leasing", leased.vehicle(), sellers, catalogue, DemoDetails.leasedDescription(leased),
                    null, new LeasingDeclaration(OfferType.LEASING, leased.type(), leased.monthlyEuros() * 100,
                            leased.firstPaymentEuros() * 100, leased.durationMonths(), leased.mileagePerYear(),
                            leased.optionEuros() == null ? null : leased.optionEuros() * 100)));
        }
        return seeded;
    }

    private Seeded publish(String part, DemoCatalogue.Vehicle vehicle, Map<String, UUID> sellers,
                           Map<String, UUID[]> catalogue, String description, DamageDeclaration damage,
                           LeasingDeclaration offer) {
        UUID sellerId = sellers.get(vehicle.sellerKey());
        CreateListingRequest request = DemoData.request(vehicle,
                catalogue.get(vehicle.makeSlug() + "/" + vehicle.modelSlug()), description, damage, offer);
        UUID listingId = listings.create(sellerId, request).id();
        jdbc.update("""
                INSERT INTO listing_image (id, listing_id, position, status, storage_key, content_type, byte_size,
                                           width, height, uploaded_at)
                VALUES (?, ?, 0, 'READY', ?, 'image/jpeg', 12345, 1600, 1200, now())""",
                com.autox.common.UuidV7.generate(), listingId, "listings/" + listingId + "/measure.jpg");
        listings.publish(sellerId, true, listingId);
        jdbc.update("""
                UPDATE listing SET moderation_status = 'APPROVED',
                                   published_at = now() - make_interval(days => ?)
                 WHERE id = ?""", vehicle.publishedDaysAgo(), listingId);
        return new Seeded(listingId, part, vehicle.title(), request);
    }

    private Map<String, UUID> sellers() {
        Country france = countries.findEnabledByCode("FR").orElseThrow();
        Map<String, UUID> ids = new HashMap<>();
        for (DemoCatalogue.Seller seller : DemoCatalogue.SELLERS) {
            UUID id = transactions.execute(status -> {
                AppUser user = AppUser.register(seller.email(), "{noop}unused", seller.role(), seller.displayName(),
                        france, "fr-FR");
                user.setActiveListingLimit((short) 0);
                users.saveAndFlush(user);
                if (seller.role() == UserRole.PROFESSIONNEL) {
                    proProfiles.save(ProProfile.forUser(user, seller.companyName(), seller.registrationNumber()));
                }
                return user.getId();
            });
            jdbc.update("UPDATE app_user SET created_at = now() - interval '1 year' WHERE id = ?", id);
            ids.put(seller.key(), id);
        }
        return ids;
    }

    private Map<String, UUID[]> catalogue() {
        Map<String, UUID[]> ids = new HashMap<>();
        for (DemoCatalogue.Make definition : DemoCatalogue.MAKES) {
            VehicleMake make = jdbc.queryForList("SELECT id FROM vehicle_make WHERE slug = ?", UUID.class,
                            definition.slug()).stream().findFirst()
                    .flatMap(makes::findById)
                    .orElseGet(() -> makes.saveAndFlush(VehicleMake.of(definition.slug(), definition.name())));
            for (DemoCatalogue.Model modelDefinition : definition.models()) {
                VehicleModel model = jdbc.queryForList("SELECT id FROM vehicle_model WHERE make_id = ? AND slug = ?",
                                UUID.class, make.getId(), modelDefinition.slug()).stream().findFirst()
                        .flatMap(models::findById)
                        .orElseGet(() -> models.saveAndFlush(
                                VehicleModel.of(make, modelDefinition.slug(), modelDefinition.name())));
                ids.put(definition.slug() + "/" + modelDefinition.slug(), new UUID[] {make.getId(), model.getId()});
            }
        }
        return ids;
    }
}
