// Local configuration only; never registers a project, builds, submits or deploys.
const { configureDelivery } = require("./config/delivery.cjs");
module.exports = ({ config }) => configureDelivery(config, process.env);
