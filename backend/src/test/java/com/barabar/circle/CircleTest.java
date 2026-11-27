package com.barabar.circle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.barabar.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Circles and their members, against MySQL. */
class CircleTest extends IntegrationTest {

    private Signed asha;
    private Signed rohit;

    @BeforeEach
    void users() throws Exception {
        asha = register("Asha Rao", "asha@example.com");
        rohit = register("Rohit Verma", "rohit@example.com");
    }

    private MockHttpServletRequestBuilder patchJson(String path, String body) {
        return patch(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder deleteJson(String path, String body) {
        return delete(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private int activityCount(long circleId, String type) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM activity_logs WHERE circle_id = ? AND type = ?", Integer.class, circleId, type);
    }

    @Nested
    class Creating {

        @Test
        void makesTheCreatorTheOnlyMemberAndAdmin() throws Exception {
            long id = idOf(as(asha, postJson(
                            "/api/v1/circles",
                            json("{'name':'  Goa 2026 ','description':' Four days by the sea ','icon':'sun'}")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.name").value("Goa 2026"))
                    .andExpect(jsonPath("$.description").value("Four days by the sea"))
                    .andExpect(jsonPath("$.icon").value("sun"))
                    .andExpect(jsonPath("$.currency").value("INR"))
                    .andExpect(jsonPath("$.simplifyDebts").value(true))
                    .andExpect(jsonPath("$.memberCount").value(1))
                    .andExpect(jsonPath("$.members[0].displayName").value("Asha Rao"))
                    .andExpect(jsonPath("$.yourRole").value("ADMIN"))
                    .andExpect(jsonPath("$.yourNetMinor").value(0))
                    .andExpect(jsonPath("$.version").value(0))
                    .andReturn());

            as(asha, get("/api/v1/circles/" + id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.members.length()").value(1))
                    .andExpect(jsonPath("$.members[0].isYou").value(true))
                    .andExpect(jsonPath("$.members[0].hasAccount").value(true))
                    .andExpect(jsonPath("$.members[0].role").value("ADMIN"))
                    // Other people's contact details are never part of a member.
                    .andExpect(jsonPath("$.members[0].email").doesNotExist());
            assertThat(activityCount(id, "CIRCLE_CREATED")).isEqualTo(1);
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
            "{'name':'','icon':'sun'}                 | name",
            "{'name':'   ','icon':'sun'}              | name",
            "{'icon':'sun'}                           | name",
            "{'name':'Goa','icon':'dragon'}           | icon",
            "{'name':'Goa'}                           | icon",
        })
        void rejectsInvalidInput(String body, String field) throws Exception {
            as(asha, postJson("/api/v1/circles", json(body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='" + field + "')]").exists());
        }

        @Test
        void enforcesLengthLimits() throws Exception {
            as(asha, postJson("/api/v1/circles", json("{'name':'%s','icon':'sun'}", "x".repeat(61))))
                    .andExpect(status().isBadRequest());
            as(asha, postJson(
                            "/api/v1/circles",
                            json("{'name':'Goa','icon':'sun','description':'%s'}", "x".repeat(201))))
                    .andExpect(status().isBadRequest());
            as(asha, postJson("/api/v1/circles", json("{'name':'%s','icon':'sun'}", "x".repeat(60))))
                    .andExpect(status().isCreated());
        }
    }

    @Nested
    class Listing {

        @Test
        void showsOnlyTheCallersOwnCirclesNewestFirst() throws Exception {
            createCircle(asha, "Goa 2026");
            createCircle(asha, "Flat 4B");
            createCircle(rohit, "Rohit only");

            as(asha, get("/api/v1/circles"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.items.length()").value(2))
                    .andExpect(jsonPath("$.items[0].name").value("Flat 4B"))
                    .andExpect(jsonPath("$.items[1].name").value("Goa 2026"));
            as(rohit, get("/api/v1/circles")).andExpect(jsonPath("$.items.length()").value(1));
        }

        @Test
        void isEmptyForANewUser() throws Exception {
            as(asha, get("/api/v1/circles")).andExpect(jsonPath("$.items.length()").value(0));
        }

        @Test
        void countsPlaceholdersButNotDepartedMembers() throws Exception {
            long circle = createCircle(asha, "Goa 2026");
            addPerson(asha, circle, "Meera");
            long kabir = addPerson(asha, circle, "Kabir");
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + kabir)).andExpect(status().isNoContent());

            as(asha, get("/api/v1/circles"))
                    .andExpect(jsonPath("$.items[0].memberCount").value(2))
                    .andExpect(jsonPath("$.items[0].members.length()").value(2));
        }
    }

    @Nested
    class Updating {

        @Test
        void changesOnlyTheFieldsSentAndBumpsTheVersion() throws Exception {
            long id = createCircle(asha, "Goa 2026");

            as(asha, patchJson("/api/v1/circles/" + id, json("{'name':'Goa 2027','version':0}")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.name").value("Goa 2027"))
                    .andExpect(jsonPath("$.icon").value("sun"))
                    .andExpect(jsonPath("$.version").value(1));
            as(asha, patchJson(
                            "/api/v1/circles/" + id,
                            json("{'description':'Sea','icon':'plane','simplifyDebts':false,'version':1}")))
                    .andExpect(jsonPath("$.name").value("Goa 2027"))
                    .andExpect(jsonPath("$.description").value("Sea"))
                    .andExpect(jsonPath("$.icon").value("plane"))
                    .andExpect(jsonPath("$.simplifyDebts").value(false))
                    .andExpect(jsonPath("$.version").value(2));
            // An empty description clears it.
            as(asha, patchJson("/api/v1/circles/" + id, json("{'description':'','version':2}")))
                    .andExpect(jsonPath("$.description").value((Object) null));
            assertThat(activityCount(id, "CIRCLE_UPDATED")).isEqualTo(3);
        }

        @Test
        void refusesAStaleVersionSoTwoEditorsCannotOverwriteEachOther() throws Exception {
            long id = createCircle(asha, "Goa 2026");
            as(asha, patchJson("/api/v1/circles/" + id, json("{'name':'First edit','version':0}")))
                    .andExpect(status().isOk());

            as(asha, patchJson("/api/v1/circles/" + id, json("{'name':'Second edit','version':0}")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CONFLICT_STALE_VERSION"));
            as(asha, get("/api/v1/circles/" + id)).andExpect(jsonPath("$.name").value("First edit"));
        }

        @Test
        void requiresTheVersionAndValidValues() throws Exception {
            long id = createCircle(asha, "Goa 2026");
            as(asha, patchJson("/api/v1/circles/" + id, json("{'name':'No version'}")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("version"));
            as(asha, patchJson("/api/v1/circles/" + id, json("{'icon':'dragon','version':0}")))
                    .andExpect(status().isBadRequest());
            as(asha, patchJson("/api/v1/circles/" + id, json("{'name':'','version':0}")))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    class Deleting {

        @Test
        void needsTheExactNameAndThenHidesTheCircleFromEveryone() throws Exception {
            long id = createCircle(asha, "Goa 2026");
            join(asha, id, rohit, "Rohit");

            as(asha, deleteJson("/api/v1/circles/" + id, json("{'confirmName':'goa 2026'}")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("confirmName"));
            as(asha, deleteJson("/api/v1/circles/" + id, json("{'confirmName':'Goa 2026'}")))
                    .andExpect(status().isNoContent());

            for (Signed who : new Signed[] {asha, rohit}) {
                as(who, get("/api/v1/circles/" + id)).andExpect(status().isNotFound());
                as(who, get("/api/v1/circles")).andExpect(jsonPath("$.items.length()").value(0));
            }
            // Soft delete: the row is kept for the purge job.
            assertThat(jdbc.queryForObject(
                            "SELECT COUNT(*) FROM circles WHERE id = ? AND deleted_at IS NOT NULL", Integer.class, id))
                    .isEqualTo(1);
        }
    }

    @Nested
    class Members {

        private long circle;

        @BeforeEach
        void circle() throws Exception {
            circle = createCircle(asha, "Goa 2026");
        }

        @Test
        void aPersonAddedByNameIsAPlaceholderMember() throws Exception {
            as(asha, postJson("/api/v1/circles/" + circle + "/members", json("{'displayName':'  Meera  '}")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.displayName").value("Meera"))
                    .andExpect(jsonPath("$.role").value("MEMBER"))
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.hasAccount").value(false))
                    .andExpect(jsonPath("$.isYou").value(false))
                    .andExpect(jsonPath("$.invitePending").value(false));

            as(asha, get("/api/v1/circles/" + circle + "/members")).andExpect(jsonPath("$.items.length()").value(2));
            assertThat(activityCount(circle, "MEMBER_ADDED")).isEqualTo(1);
        }

        @Test
        void namesMustBePresentAndUniqueWithinTheCircleIgnoringCase() throws Exception {
            addPerson(asha, circle, "Meera");
            for (String name : new String[] {"meera", "MEERA", "asha rao"}) {
                as(asha, postJson("/api/v1/circles/" + circle + "/members", json("{'displayName':'%s'}", name)))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.fieldErrors[0].field").value("displayName"));
            }
            as(asha, postJson("/api/v1/circles/" + circle + "/members", json("{'displayName':''}")))
                    .andExpect(status().isBadRequest());
            // The same name is fine in a different circle.
            addPerson(asha, createCircle(asha, "Flat 4B"), "Meera");
        }

        @Test
        void aCircleHoldsFiftyPeopleAndRefusesTheFiftyFirst() throws Exception {
            for (int i = 2; i <= 50; i++) {
                addPerson(asha, circle, "Person " + i);
            }
            as(asha, postJson("/api/v1/circles/" + circle + "/members", json("{'displayName':'One too many'}")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("MEMBER_LIMIT_REACHED"));
        }

        @Test
        void anyoneCanRenameThemselfButOnlyAnAdminCanRenameOthers() throws Exception {
            long rohitMember = join(asha, circle, rohit, "Rohit");
            long meera = addPerson(asha, circle, "Meera");

            as(rohit, patchJson(
                            "/api/v1/circles/" + circle + "/members/" + rohitMember, json("{'displayName':'Ro'}")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.displayName").value("Ro"));
            as(rohit, patchJson("/api/v1/circles/" + circle + "/members/" + meera, json("{'displayName':'M'}")))
                    .andExpect(status().isForbidden());
            as(asha, patchJson("/api/v1/circles/" + circle + "/members/" + meera, json("{'displayName':'Meera K'}")))
                    .andExpect(jsonPath("$.displayName").value("Meera K"));
            as(asha, patchJson("/api/v1/circles/" + circle + "/members/" + meera, json("{'displayName':'ro'}")))
                    .andExpect(status().isBadRequest());
            assertThat(activityCount(circle, "MEMBER_RENAMED")).isEqualTo(2);
        }

        @Test
        void onlyAnAdminChangesRolesAndOnlySomeoneWithAnAccountCanBecomeAdmin() throws Exception {
            long rohitMember = join(asha, circle, rohit, "Rohit");
            long meera = addPerson(asha, circle, "Meera");
            String rohitPath = "/api/v1/circles/" + circle + "/members/" + rohitMember;

            as(rohit, patchJson(rohitPath, json("{'role':'ADMIN'}"))).andExpect(status().isForbidden());
            as(asha, patchJson("/api/v1/circles/" + circle + "/members/" + meera, json("{'role':'ADMIN'}")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("role"));
            as(asha, patchJson(rohitPath, json("{'role':'ADMIN'}")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.role").value("ADMIN"));
            // Now Rohit can do admin things.
            as(rohit, patchJson("/api/v1/circles/" + circle, json("{'name':'Renamed by Rohit','version':0}")))
                    .andExpect(status().isOk());
            assertThat(activityCount(circle, "MEMBER_ROLE_CHANGED")).isEqualTo(1);
        }

        @Test
        void theLastAdminCannotBeDemotedOrLeave() throws Exception {
            long rohitMember = join(asha, circle, rohit, "Rohit");
            long ashaMember = jdbc.queryForObject(
                    "SELECT id FROM circle_members WHERE circle_id = ? AND user_id = ?", Long.class, circle,
                    asha.userId());
            String ashaPath = "/api/v1/circles/" + circle + "/members/" + ashaMember;

            as(asha, patchJson(ashaPath, json("{'role':'MEMBER'}")))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("LAST_ADMIN"));
            as(asha, delete(ashaPath)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAST_ADMIN"));

            // After promoting someone else, both become possible.
            as(asha, patchJson("/api/v1/circles/" + circle + "/members/" + rohitMember, json("{'role':'ADMIN'}")));
            as(asha, delete(ashaPath)).andExpect(status().isNoContent());
            as(asha, get("/api/v1/circles/" + circle)).andExpect(status().isNotFound());
            as(rohit, get("/api/v1/circles/" + circle))
                    .andExpect(jsonPath("$.memberCount").value(1))
                    .andExpect(jsonPath("$.members[?(@.status=='LEFT')].displayName").value("Asha Rao"));
            assertThat(activityCount(circle, "MEMBER_LEFT")).isEqualTo(1);
        }

        @Test
        void aMemberCanLeaveAndAnAdminCanRemoveButAMemberCannotRemoveOthers() throws Exception {
            long rohitMember = join(asha, circle, rohit, "Rohit");
            long meera = addPerson(asha, circle, "Meera");

            as(rohit, delete("/api/v1/circles/" + circle + "/members/" + meera)).andExpect(status().isForbidden());
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + rohitMember)).andExpect(status().isNoContent());

            as(rohit, get("/api/v1/circles/" + circle)).andExpect(status().isNotFound());
            as(asha, get("/api/v1/circles/" + circle))
                    .andExpect(jsonPath("$.members[?(@.id==" + rohitMember + ")].status").value("REMOVED"));
            // Acting on someone who has already gone is a 404.
            as(asha, delete("/api/v1/circles/" + circle + "/members/" + rohitMember)).andExpect(status().isNotFound());
            assertThat(activityCount(circle, "MEMBER_REMOVED")).isEqualTo(1);
        }

        @Test
        void anUnclaimedPlaceholderIsDeletedOutrightTogetherWithItsLink() throws Exception {
            long meera = addPerson(asha, circle, "Meera");
            inviteToken(asha, circle, meera);

            as(asha, delete("/api/v1/circles/" + circle + "/members/" + meera)).andExpect(status().isNoContent());

            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM circle_members WHERE id = ?", Integer.class, meera))
                    .isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM invitations", Integer.class)).isZero();
            // The name is free again.
            addPerson(asha, circle, "Meera");
        }
    }

    @Nested
    class Authorisation {

        /** Every circle-scoped request, as: someone outside the circle, a plain member, and nobody. */
        @Test
        void outsidersGet404MembersGet403OnAdminActionsAndAnonymousCallersGet401() throws Exception {
            long circle = createCircle(asha, "Goa 2026");
            long meera = addPerson(asha, circle, "Meera");
            Signed kabir = register("Kabir", "kabir@example.com");
            join(asha, circle, kabir, "Kabir");
            String base = "/api/v1/circles/" + circle;

            MockHttpServletRequestBuilder[] everything = {
                get(base),
                patchJson(base, json("{'name':'X','version':0}")),
                deleteJson(base, json("{'confirmName':'Goa 2026'}")),
                get(base + "/members"),
                postJson(base + "/members", json("{'displayName':'Intruder'}")),
                patchJson(base + "/members/" + meera, json("{'displayName':'X'}")),
                delete(base + "/members/" + meera),
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        base + "/members/" + meera + "/invitation"),
                delete(base + "/members/" + meera + "/invitation"),
            };
            for (MockHttpServletRequestBuilder request : everything) {
                // Rohit is not in the circle: indistinguishable from a circle that does not exist.
                as(rohit, request).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
            }
            as(rohit, get("/api/v1/circles/999999")).andExpect(status().isNotFound());

            MockHttpServletRequestBuilder[] adminOnly = {
                patchJson(base, json("{'name':'X','version':0}")),
                deleteJson(base, json("{'confirmName':'Goa 2026'}")),
                patchJson(base + "/members/" + meera, json("{'displayName':'X'}")),
                patchJson(base + "/members/" + meera, json("{'role':'MEMBER','displayName':'Y'}")),
                delete(base + "/members/" + meera),
            };
            for (MockHttpServletRequestBuilder request : adminOnly) {
                as(kabir, request).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
            }

            MockHttpServletRequestBuilder[] anonymous = {
                get("/api/v1/circles"),
                postJson("/api/v1/circles", json("{'name':'X','icon':'sun'}")),
                get(base),
                get(base + "/members"),
                postJson("/api/v1/invitations/accept", json("{'token':'x'}")),
            };
            for (MockHttpServletRequestBuilder request : anonymous) {
                mvc.perform(request).andExpect(status().isUnauthorized());
            }

            // Nothing above changed the circle.
            as(asha, get(base))
                    .andExpect(jsonPath("$.name").value("Goa 2026"))
                    .andExpect(jsonPath("$.memberCount").value(3));
        }

        @Test
        void aMemberIdFromAnotherCircleCannotBeReachedThroughYourOwnCircle() throws Exception {
            long mine = createCircle(asha, "Mine");
            long theirs = createCircle(rohit, "Theirs");
            long theirMember = addPerson(rohit, theirs, "Secret");

            as(asha, patchJson("/api/v1/circles/" + mine + "/members/" + theirMember, json("{'displayName':'Hacked'}")))
                    .andExpect(status().isNotFound());
            as(asha, delete("/api/v1/circles/" + mine + "/members/" + theirMember)).andExpect(status().isNotFound());
            as(asha, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                            "/api/v1/circles/" + mine + "/members/" + theirMember + "/invitation"))
                    .andExpect(status().isNotFound());
            as(rohit, get("/api/v1/circles/" + theirs + "/members"))
                    .andExpect(jsonPath("$.items[1].displayName").value("Secret"));
        }
    }
}
