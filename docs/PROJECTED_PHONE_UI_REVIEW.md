# Projected screens and phone calls

## Calls since 0.0.67

NewEra 0.0.66 had a phone app of its own for the car, NewEra Phone, with recent calls, contacts and a keypad. It is gone. The phone app of Android does all of that already, knows the calls of the person, and opens in the car like every other app. With it went the permissions for contacts, the list of calls, calling and answering. Android takes them back with the update.

| Question | Answer |
| --- | --- |
| How do I call from the car? | Open the phone app of your phone on the car screen, from its card on Home or from the list of apps |
| Where is it in the bar? | Like every app: only while it is open |
| Who shows an incoming call? | The car itself when the phone is connected to it over Bluetooth, and the phone |
| Does a call take the map away? | No. Where Android shows the page of the call over the page of NewEra, NewEra comes back at once and the call goes on |
| Who carries the voice? | Bluetooth, straight between the car and Android. CarLife and CarLink carry no calls |
| What does NewEra learn about a call? | That there is one. The sound of the apps pauses, and head units that show it are told. Who calls is on the card of the car screen, as the phone app says it in its notification, and is kept nowhere |

**Bluetooth for calls** has a card on the home page of NewEra and a page **Calls and Bluetooth** in the settings. Both say who takes the calls: your car, or headphones, a watch or a speaker by name. Up to 0.0.66 NewEra took any of those for the car.

## How the car gets to Bluetooth (since 0.0.69)

| What stands in the way | What NewEra does |
| --- | --- |
| Bluetooth is off | Turns it on once for a trip. On the page one button does it |
| The head unit has never been paired | Many head units tell their Bluetooth address over the cable. NewEra then begins the pairing, and Android and the car show the same number to agree to. At most three times in a trip, and never again after a “no” |
| The head unit waits for a word from the phone | It asks over the cable whether the phone is ready, and in Baidu's own head unit nothing can be paired before the answer. NewEra never answered up to 0.0.69. Now it does, with the address and the name of the phone, and waits until the head unit says that it is ready too |
| The head unit can begin the pairing itself | It says so (`BLUETOOTH_AUTO_PAIR`). NewEra asks it once in a trip, when nothing is paired or what is paired does not answer |
| The car is paired and does not connect | NewEra calls it, in rounds that grow longer |
| “Phone calls” is switched off for the car in Android | The page says so, and **Turn on calls** switches it on |
| The car takes the music only | The page says that the phone has to be chosen for calls in the car itself. No phone can change that |
| The car has forgotten the phone, or the phone the car | **Pair it anew** leads through both halves. The one in the phone NewEra does itself, the one in the car only a person can do |
| The car plays the music, and nobody takes the calls | NewEra asks it for the calls too, after 20 seconds and once more after a minute |
| The link breaks on the way | It is brought back after 8 seconds. A link that somebody ends by hand stays ended |
| Several cars or devices are paired | **Car for calls** says which one is yours |
| The phone rings and the car is not connected | NewEra calls the car at once, without waiting for the next round. Until the car has the voices, the card of the call says where they are heard |
| You listen with headphones | They stay. NewEra never calls headphones, a speaker or a watch |

The rules stand in `CarReachPolicy` and are tested. What a real head unit answers could not be tried without a car.

## Setup and hardware check

1. On the handset, allow **NewEra → Settings → Calls and Bluetooth → Phone call permission**. Reconnect projection if it was allowed after starting the session.
2. Let NewEra pair the vehicle, or pair it in Android's Bluetooth settings, and check that **Phone calls** is on for it. This also applies when CarLife projection is connected over USB.
3. Open the phone app of the phone on the car screen, in NewEra Launcher and in Android Desktop. Check an outgoing call from it, and an incoming call while a map is open: the map and the bar have to stay. Check both SIMs where available.
4. Verify that both callers can hear one another using the car speakers and microphone. Disconnect Bluetooth during a call and verify the handset route. Repeat after reconnecting projection and verify media resumes when the player produces sound.
5. Check the compact layouts and rotary navigation, plus native call notifications on each supported VW receiver.
